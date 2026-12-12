package com.aic.core.wallet.api;

import com.aic.core.system.application.AuditService;
import com.aic.core.wallet.application.BlockchainIndexer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/wallet")
public class WalletController {
    public record WalletRequest(@NotBlank String walletAddress, long chainId,
        @NotBlank String networkName, @NotBlank String nativeSymbol) {}
    public record ChallengeRequest(@NotBlank String walletAddress) {}
    public record ChallengeResponse(UUID challengeId, String message, Instant expiresAt) {}
    public record VerifyRequest(UUID challengeId, @NotBlank String walletAddress, @NotBlank String signature,
        long chainId, @NotBlank String networkName, @NotBlank String nativeSymbol) {}

    private final JdbcTemplate jdbc;
    private final BlockchainIndexer indexer;
    private final AuditService audit;
    private final boolean walletTransferEnabled;
    private final boolean securityEnabled;

    public WalletController(JdbcTemplate jdbc, BlockchainIndexer indexer, AuditService audit,
            @org.springframework.beans.factory.annotation.Value("${aic.wallet-transfer-enabled:false}") boolean walletTransferEnabled,
            @org.springframework.beans.factory.annotation.Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.indexer = indexer; this.audit = audit; this.walletTransferEnabled = walletTransferEnabled; this.securityEnabled = securityEnabled;
    }

    @GetMapping
    public Map<String,Object> get(Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT id,wallet_address,chain_id,network_name,native_symbol,last_scanned_block,last_balance,last_checked_at,updated_at,ownership_verified_at,wallet_provider FROM aic_wallet_config WHERE id=1");
        return Map.of("configured", !rows.isEmpty(), "wallet", rows.isEmpty() ? Map.of() : rows.getFirst(),
            "watchOnly", true, "signingEnabled", false,
            "ownershipVerified", !rows.isEmpty() && rows.getFirst().get("ownership_verified_at") != null,
            "walletTransferEnabled", walletTransferEnabled);
    }

    @PutMapping
    public Map<String,Object> configure(@Valid @RequestBody WalletRequest request, Authentication auth) {
        requireOwner(auth);
        String address = request.walletAddress().trim();
        if (!address.matches("(?i)^0x[0-9a-f]{40}$")) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "A valid EVM public address is required");
        if (request.chainId() <= 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "chainId must be positive");
        jdbc.update("""
            INSERT INTO aic_wallet_config(id,wallet_address,chain_id,network_name,native_symbol)
            VALUES (1,?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET wallet_address=EXCLUDED.wallet_address, chain_id=EXCLUDED.chain_id,
                network_name=EXCLUDED.network_name, native_symbol=EXCLUDED.native_symbol,
                ownership_verified_at=NULL,wallet_provider='MANUAL',
                last_scanned_block=NULL,last_balance=NULL,last_checked_at=NULL,updated_at=now()
            """, address, request.chainId(), request.networkName(), request.nativeSymbol().toUpperCase());
        audit.record(auth.getName(), "WATCH_ONLY_WALLET_CONFIGURED", "WALLET", UUID.randomUUID(),
            Map.of("address", address, "chainId", request.chainId(), "network", request.networkName()));
        return get(auth);
    }


    @PostMapping("/challenge")
    public ChallengeResponse challenge(@Valid @RequestBody ChallengeRequest request, Authentication auth) {
        requireOwner(auth);
        String address = normalizeAddress(request.walletAddress());
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        Instant expires = now.plus(5, ChronoUnit.MINUTES);
        String message = "AIC Wallet Ownership Verification\n"
            + "Domain: " + "AIC local owner dashboard" + "\n"
            + "Address: " + address + "\n"
            + "Nonce: " + UUID.randomUUID() + "\n"
            + "Issued At: " + now + "\n"
            + "Expiration Time: " + expires + "\n"
            + "Purpose: Prove wallet ownership for watch-only treasury tracking. This does not authorize transfers.";
        jdbc.update("INSERT INTO aic_wallet_challenges(id,wallet_address,challenge_message,expires_at) VALUES (?,?,?,?)",
            id, address, message, java.sql.Timestamp.from(expires));
        return new ChallengeResponse(id, message, expires);
    }

    @PostMapping("/verify")
    @org.springframework.transaction.annotation.Transactional
    public Map<String,Object> verify(@Valid @RequestBody VerifyRequest request, Authentication auth) {
        requireOwner(auth);
        String address = normalizeAddress(request.walletAddress());
        if (request.chainId() <= 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "chainId must be positive");
        var rows = jdbc.queryForList("SELECT * FROM aic_wallet_challenges WHERE id=? FOR UPDATE", request.challengeId());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet challenge not found");
        var challenge = rows.getFirst();
        Boolean validChallenge = jdbc.queryForObject("SELECT (consumed_at IS NULL AND expires_at > now()) FROM aic_wallet_challenges WHERE id=?", Boolean.class, request.challengeId());
        if (!Boolean.TRUE.equals(validChallenge))
            throw new ResponseStatusException(HttpStatus.GONE, "Wallet challenge expired or already used");
        if (!address.equalsIgnoreCase(String.valueOf(challenge.get("wallet_address"))))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Wallet address does not match the challenge");
        try {
            byte[] signature = Numeric.hexStringToByteArray(request.signature());
            if (signature.length != 65) throw new IllegalArgumentException("Invalid signature length");
            byte v = signature[64];
            if (v < 27) v += 27;
            Sign.SignatureData signatureData = new Sign.SignatureData(v,
                java.util.Arrays.copyOfRange(signature, 0, 32), java.util.Arrays.copyOfRange(signature, 32, 64));
            var publicKey = Sign.signedPrefixedMessageToKey(
                String.valueOf(challenge.get("challenge_message")).getBytes(StandardCharsets.UTF_8), signatureData);
            String recovered = "0x" + Keys.getAddress(publicKey);
            if (!recovered.equalsIgnoreCase(address)) throw new IllegalArgumentException("Signature does not match wallet address");
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Wallet signature verification failed");
        }
        jdbc.update("UPDATE aic_wallet_challenges SET consumed_at=now() WHERE id=?", request.challengeId());
        jdbc.update("""
            INSERT INTO aic_wallet_config(id,wallet_address,chain_id,network_name,native_symbol,ownership_verified_at,wallet_provider)
            VALUES (1,?,?,?,?,now(),'METAMASK')
            ON CONFLICT(id) DO UPDATE SET wallet_address=EXCLUDED.wallet_address,chain_id=EXCLUDED.chain_id,
                network_name=EXCLUDED.network_name,native_symbol=EXCLUDED.native_symbol,
                ownership_verified_at=now(),wallet_provider='METAMASK',last_scanned_block=NULL,
                last_balance=NULL,last_checked_at=NULL,updated_at=now()
            """, address, request.chainId(), request.networkName(), request.nativeSymbol().toUpperCase());
        audit.record(auth.getName(), "METAMASK_WALLET_VERIFIED", "WALLET", request.challengeId(),
            Map.of("address", address, "chainId", request.chainId()));
        return get(auth);
    }

    private String normalizeAddress(String value) {
        String address = value.trim();
        if (!address.matches("(?i)^0x[0-9a-f]{40}$"))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "A valid EVM public address is required");
        return address;
    }

    private void requireOwner(Authentication auth) {
        if (!securityEnabled) return;
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName()) ||
            auth.getAuthorities().stream().noneMatch(a -> "ROLE_OWNER".equals(a.getAuthority())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Owner authentication is required");
    }

    @GetMapping("/transactions")
    public Map<String,Object> transactions(Authentication auth) {
        requireOwner(auth);
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_blockchain_transactions ORDER BY block_number DESC,detected_at DESC LIMIT 300"));
    }

    @PostMapping("/transactions/{transactionId}/recognize-income")
    @org.springframework.transaction.annotation.Transactional
    public Map<String,Object> recognizeIncome(@PathVariable UUID transactionId, Authentication auth) {
        requireOwner(auth);
        var wallets = jdbc.queryForList("SELECT wallet_address FROM aic_wallet_config WHERE id=1 AND ownership_verified_at IS NOT NULL");
        if (wallets.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Verify your MetaMask wallet before recognizing income");
        var rows = jdbc.queryForList("SELECT * FROM aic_blockchain_transactions WHERE id=? FOR UPDATE", transactionId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet transaction not found");
        var tx = rows.getFirst();
        if (!String.valueOf(wallets.getFirst().get("wallet_address")).equalsIgnoreCase(String.valueOf(tx.get("to_address"))))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only incoming transfers to the verified wallet can be recognized");
        if ("INCOME_RECORDED".equals(tx.get("status"))) return jdbc.queryForMap("SELECT * FROM aic_income_records WHERE source_name='METAMASK' AND external_reference=?", tx.get("chain_id") + ":" + tx.get("tx_hash") + ":" + tx.get("log_index"));
        if (!"DETECTED".equals(tx.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Transaction is not eligible for income recognition");
        String externalReference = tx.get("chain_id") + ":" + tx.get("tx_hash") + ":" + tx.get("log_index");
        String providerReference = tx.get("chain_id") + ":" + tx.get("tx_hash") + ":" + tx.get("log_index");
        String idempotencyKey = "wallet:" + externalReference;
        String hash = sha256(externalReference + "|" + tx.get("amount") + "|" + tx.get("asset_symbol"));
        UUID incomeId = UUID.randomUUID();
        jdbc.update("INSERT INTO aic_income_records(id,source_name,description,amount,currency,status,external_reference,received_at) VALUES (?,'METAMASK',?,?,?,?,?,now())",
            incomeId, "Incoming on-chain transfer from " + tx.get("from_address"), tx.get("amount"), tx.get("asset_symbol"), "RECEIVED", externalReference);
        UUID paymentId = UUID.randomUUID();
        jdbc.update("INSERT INTO aic_payment_records(id,provider,provider_reference,idempotency_key,request_hash,amount,currency,status,income_record_id,received_at,created_by) VALUES (?,'METAMASK',?,?,?,?,?,'RECEIVED',?,now(),?)",
            paymentId, providerReference, idempotencyKey, hash, tx.get("amount"), tx.get("asset_symbol"), incomeId, auth.getName());
        jdbc.update("UPDATE aic_blockchain_transactions SET status='INCOME_RECORDED' WHERE id=?", transactionId);
        audit.record(auth.getName(), "METAMASK_INCOME_RECOGNIZED", "INCOME", incomeId,
            Map.of("transactionId", transactionId.toString(), "txHash", String.valueOf(tx.get("tx_hash")), "amount", String.valueOf(tx.get("amount")), "asset", String.valueOf(tx.get("asset_symbol"))));
        return jdbc.queryForMap("SELECT * FROM aic_income_records WHERE id=?", incomeId);
    }

    private String sha256(String value) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    @PostMapping("/refresh")
    public Map<String,Object> refresh(Authentication auth) {
        requireOwner(auth);
        try {
            var result = indexer.refreshNow();
            audit.record(auth.getName(), "WALLET_REFRESHED", "WALLET", UUID.randomUUID(),
                Map.of("chainId", result.get("chainId"), "scannedThroughBlock", result.get("scannedThroughBlock")));
            return result;
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage());
        }
    }
}
