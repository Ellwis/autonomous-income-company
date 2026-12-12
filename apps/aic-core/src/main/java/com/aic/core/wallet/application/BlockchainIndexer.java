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

    public BlockchainIndexer(JdbcTemplate jdbc,
            @Value("${aic.blockchain-enabled:false}") boolean enabled,
            @Value("${aic.evm-rpc-urls:}") String urls) {
        this.jdbc = jdbc;
        this.enabled = enabled;
        this.rpcUrls = urls == null || urls.isBlank() ? List.of() :
            java.util.Arrays.stream(urls.split(",")).map(String::trim).filter(s -> !s.isBlank()).toList();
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
        long cursor = cursorValue == null ? Math.max(0, latest - 3) : ((Number) cursorValue).longValue();
        long scanTo = Math.min(latest, cursor + 10);

        for (long block = cursor + 1; block <= scanTo; block++) {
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

        String balanceHex = rpcString(rpcUrl, "eth_getBalance", List.of(address, "latest"));
        BigInteger balanceWei = new BigInteger(balanceHex.substring(2), 16);
        BigDecimal balance = new BigDecimal(balanceWei).divide(new BigDecimal("1000000000000000000"), 18, RoundingMode.DOWN);
        jdbc.update("UPDATE aic_wallet_config SET last_scanned_block=?, last_balance=?, last_checked_at=now(), updated_at=now() WHERE id=1",
            scanTo, balance.toPlainString());
        return Map.of("walletAddress", address, "chainId", configuredChain, "latestBlock", latest,
            "scannedThroughBlock", scanTo, "nativeBalance", balance.toPlainString(),
            "asset", wallet.get("native_symbol"), "transactionsRecorded", jdbc.queryForObject(
                "SELECT count(*) FROM aic_blockchain_transactions WHERE chain_id=?", Integer.class, configuredChain));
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
