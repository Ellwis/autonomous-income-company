package com.aic.core.wallet.application;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class BlockchainIndexer {
    private static final Logger log = LoggerFactory.getLogger(BlockchainIndexer.class);
    private final JdbcTemplate jdbc;
    private final RestClient rpc = RestClient.create();
    private final boolean enabled;
    private final List<String> rpcUrls;
    private final List<TokenConfig> tokens;
    private final int confirmations;
    private record TokenConfig(long chainId, String address, String symbol, int decimals) {}
    private static final String ERC20_TRANSFER_TOPIC = "0xddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef";

    public BlockchainIndexer(JdbcTemplate jdbc,
            @Value("${aic.blockchain-enabled:false}") boolean enabled,
            @Value("${aic.evm-rpc-urls:}") String urls,
            @Value("${aic.evm-tokens:}") String tokenConfig,
            @Value("${aic.blockchain-confirmations:12}") int confirmations) {
        this.jdbc = jdbc;
        this.enabled = enabled;
        this.rpcUrls = urls == null || urls.isBlank() ? List.of() :
            java.util.Arrays.stream(urls.split(",")).map(String::trim).filter(s -> !s.isBlank()).toList();
        this.tokens = parseTokens(tokenConfig);
        this.confirmations = Math.max(0, Math.min(confirmationLimit(confirmations), 100_000));
    }

    private int confirmationLimit(int value) { return value; }

    private List<TokenConfig> parseTokens(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return java.util.Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isBlank()).map(value -> {
            String[] parts = value.split(":");
            if (parts.length != 4) throw new IllegalArgumentException("AIC_EVM_TOKENS entries must be chainId:contract:symbol:decimals");
            long chain = Long.parseLong(parts[0]);
            String address = parts[1];
            int decimals = Integer.parseInt(parts[3]);
            if (chain <= 0 || !address.matches("(?i)^0x[0-9a-f]{40}$") || !parts[2].matches("[A-Za-z0-9]{2,20}") || decimals < 0 || decimals > 18)
                throw new IllegalArgumentException("Invalid AIC_EVM_TOKENS entry");
            return new TokenConfig(chain, address, parts[2].toUpperCase(), decimals);
        }).toList();
    }

    @Scheduled(fixedDelayString = "${aic.wallet-scan-interval-ms:60000}")
    public void scheduledScan() {
        if (!enabled || rpcUrls.isEmpty()) return;
        try { refreshNow(); }
        catch (Exception ex) { log.warn("Watch-only wallet scan failed: {}", safe(ex)); }
    }

    @SuppressWarnings("unchecked")
    public Map<String,Object> refreshNow() {
        if (rpcUrls.isEmpty()) throw new IllegalStateException("EVM_RPC_URLS is not configured");
        var wallets = jdbc.queryForList("SELECT * FROM aic_wallet_config WHERE id=1");
        if (wallets.isEmpty()) throw new IllegalStateException("Wallet public address is not configured");
        Map<String,Object> wallet = wallets.getFirst();
        String address = String.valueOf(wallet.get("wallet_address"));
        long configuredChain = ((Number) wallet.get("chain_id")).longValue();
        String rpcUrl = rpcUrls.getFirst();

        String actualChainHex = rpcString(rpcUrl, "eth_chainId", List.of());
        long actualChain = new BigInteger(actualChainHex.substring(2), 16).longValue();
        if (actualChain != configuredChain) throw new IllegalStateException("Configured chainId does not match the RPC network");

        String latestHex = rpcString(rpcUrl, "eth_blockNumber", List.of());
        long latest = new BigInteger(latestHex.substring(2), 16).longValue();
        Object cursorValue = wallet.get("last_scanned_block");
        long confirmedLatest = Math.max(0, latest - confirmations);
        long cursor = cursorValue == null ? Math.max(0, confirmedLatest - 3) : ((Number) cursorValue).longValue();
        long scanTo = Math.min(confirmedLatest, cursor + 10);

        long scanFrom = cursor + 1;
        for (long block = scanFrom; block <= scanTo; block++) {
            Map<String,Object> blockResult = rpcMap(rpcUrl, "eth_getBlockByNumber",
                List.of("0x" + Long.toHexString(block), true));
            Object transactions = blockResult.get("transactions");
            if (transactions instanceof List<?> txs) {
                for (Object item : txs) {
                    if (!(item instanceof Map<?,?> tx)) continue;
                    Object to = tx.get("to");
                    if (to == null || !address.equalsIgnoreCase(String.valueOf(to))) continue;
                    String hash = String.valueOf(tx.get("hash"));
                    String from = String.valueOf(tx.get("from"));
                    String valueHex = String.valueOf(tx.get("value"));
                    BigInteger wei = new BigInteger(valueHex.substring(2), 16);
                    BigDecimal amount = new BigDecimal(wei).divide(new BigDecimal("1000000000000000000"), 18, RoundingMode.DOWN);
                    jdbc.update("""
                        INSERT INTO aic_blockchain_transactions(chain_id,tx_hash,log_index,from_address,to_address,asset_symbol,amount,block_number,status)
                        VALUES (?,?,0,?,?,?, ?,?,'DETECTED')
                        ON CONFLICT(chain_id,tx_hash,log_index) DO NOTHING
                        """, configuredChain, hash, from, address, String.valueOf(wallet.get("native_symbol")), amount, block);
                }
            }
        }

        int tokenTransfers = indexErc20Transfers(rpcUrl, address, configuredChain, scanFrom, scanTo);
        String balanceHex = rpcString(rpcUrl, "eth_getBalance", List.of(address, "latest"));
        BigInteger balanceWei = new BigInteger(balanceHex.substring(2), 16);
        BigDecimal balance = new BigDecimal(balanceWei).divide(new BigDecimal("1000000000000000000"), 18, RoundingMode.DOWN);
        jdbc.update("UPDATE aic_wallet_config SET last_scanned_block=?, last_balance=?, last_checked_at=now(), updated_at=now() WHERE id=1",
            scanTo, balance.toPlainString());
        return Map.of("walletAddress", address, "chainId", configuredChain, "latestBlock", latest,
            "scannedThroughBlock", scanTo, "nativeBalance", balance.toPlainString(),
            "asset", wallet.get("native_symbol"), "tokenTransfersIndexed", tokenTransfers,
            "transactionsRecorded", jdbc.queryForObject(
                "SELECT count(*) FROM aic_blockchain_transactions WHERE chain_id=?", Integer.class, configuredChain));
    }



    private int indexErc20Transfers(String rpcUrl, String walletAddress, long chainId, long fromBlock, long toBlock) {
        int inserted = 0;
        String paddedAddress = "0x" + "0".repeat(24) + walletAddress.substring(2).toLowerCase();
        for (TokenConfig token : tokens) {
            if (token.chainId() != chainId || fromBlock > toBlock) continue;
            Object result = rpcResult(rpcUrl, "eth_getLogs", List.of(Map.of(
                "fromBlock", "0x" + Long.toHexString(fromBlock),
                "toBlock", "0x" + Long.toHexString(toBlock),
                "address", token.address(),
                "topics", java.util.Arrays.asList(ERC20_TRANSFER_TOPIC, null, paddedAddress)
            )));
            if (!(result instanceof List<?> logs)) continue;
            for (Object value : logs) {
                if (!(value instanceof Map<?,?> log)) continue;
                Object hashValue = log.get("transactionHash");
                Object indexValue = log.get("logIndex");
                Object dataValue = log.get("data");
                Object topicsValue = log.get("topics");
                if (hashValue == null || indexValue == null || dataValue == null || !(topicsValue instanceof List<?> topics) || topics.size() < 3) continue;
                String from = "0x" + String.valueOf(topics.get(1)).substring(26);
                String to = "0x" + String.valueOf(topics.get(2)).substring(26);
                if (!walletAddress.equalsIgnoreCase(to)) continue;
                int logIndex = new BigInteger(String.valueOf(indexValue).substring(2), 16).intValue();
                long block = new BigInteger(String.valueOf(log.get("blockNumber")).substring(2), 16).longValue();
                BigInteger rawAmount = new BigInteger(String.valueOf(dataValue).substring(2), 16);
                BigDecimal amount = new BigDecimal(rawAmount).movePointLeft(token.decimals());
                inserted += jdbc.update("""
                    INSERT INTO aic_blockchain_transactions(chain_id,tx_hash,log_index,from_address,to_address,asset_symbol,amount,block_number,status,token_contract_address,token_decimals)
                    VALUES (?,?,?,?,?,?,?,?,'DETECTED',?,?)
                    ON CONFLICT(chain_id,tx_hash,log_index) DO NOTHING
                    """, chainId, hashValue, logIndex, from, to, token.symbol(), amount, block, token.address(), token.decimals());
            }
        }
        return inserted;
    }

    @SuppressWarnings("unchecked")
    private Object rpcResult(String url, String method, List<Object> params) {
        Map<String,Object> response = rpc.post().uri(url).body(Map.of("jsonrpc","2.0","id",1,"method",method,"params",params))
            .retrieve().body(Map.class);
        if (response == null || response.containsKey("error")) throw new IllegalStateException("RPC call failed: " + method);
        return response.get("result");
    }

    public Map<String,Object> verifyNativeTransfer(String txHash, String expectedFrom, String expectedTo,
            BigInteger expectedValueWei, long expectedChainId) {
        if (rpcUrls.isEmpty()) return Map.of("verified", false, "status", "RPC_NOT_CONFIGURED", "txHash", txHash);
        String rpcUrl = rpcUrls.getFirst();
        long actualChain = new BigInteger(rpcString(rpcUrl, "eth_chainId", List.of()).substring(2), 16).longValue();
        if (actualChain != expectedChainId) throw new IllegalStateException("MetaMask transaction chain does not match configured RPC network");
        Map<String,Object> tx;
        try { tx = rpcMap(rpcUrl, "eth_getTransactionByHash", List.of(txHash)); }
        catch (IllegalStateException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("eth_getTransactionByHash"))
                return Map.of("verified", false, "status", "PENDING", "txHash", txHash);
            throw ex;
        }
        String from = String.valueOf(tx.get("from"));
        String to = String.valueOf(tx.get("to"));
        String valueHex = String.valueOf(tx.get("value"));
        BigInteger value = new BigInteger(valueHex.substring(2), 16);
        if (!expectedFrom.equalsIgnoreCase(from) || !expectedTo.equalsIgnoreCase(to) || !expectedValueWei.equals(value))
            throw new IllegalStateException("On-chain transaction does not match the approved execution plan");
        return Map.of("verified", true, "from", from, "to", to, "valueWei", value.toString(), "chainId", actualChain);
    }

    public Map<String,Object> transactionReceipt(String txHash) {
        if (rpcUrls.isEmpty()) return Map.of("status", "PENDING", "reason", "RPC_NOT_CONFIGURED", "transactionHash", txHash);
        Map<String,Object> receipt;
        try { receipt = rpcMap(rpcUrls.getFirst(), "eth_getTransactionReceipt", List.of(txHash)); }
        catch (IllegalStateException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("eth_getTransactionReceipt")) return Map.of("status", "PENDING", "transactionHash", txHash);
            throw ex;
        }
        String status = String.valueOf(receipt.getOrDefault("status", "0x0"));
        return Map.of("status", "0x1".equalsIgnoreCase(status) ? "CONFIRMED" : "REVERTED",
            "blockNumber", receipt.getOrDefault("blockNumber", "0x0"), "transactionHash", txHash);
    }

    @SuppressWarnings("unchecked")
    private String rpcString(String url, String method, List<Object> params) {
        Map<String,Object> response = rpc.post().uri(url).body(Map.of("jsonrpc","2.0","id",1,"method",method,"params",params))
            .retrieve().body(Map.class);
        if (response == null || response.containsKey("error") || response.get("result") == null)
            throw new IllegalStateException("RPC call failed: " + method);
        return String.valueOf(response.get("result"));
    }

    @SuppressWarnings("unchecked")
    private Map<String,Object> rpcMap(String url, String method, List<Object> params) {
        Map<String,Object> response = rpc.post().uri(url).body(Map.of("jsonrpc","2.0","id",1,"method",method,"params",params))
            .retrieve().body(Map.class);
        if (response == null || response.containsKey("error") || !(response.get("result") instanceof Map<?,?> result))
            throw new IllegalStateException("RPC call failed: " + method);
        return (Map<String,Object>) result;
    }

    private String safe(Exception ex) {
        String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}
