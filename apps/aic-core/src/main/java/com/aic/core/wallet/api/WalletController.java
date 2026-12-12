package com.aic.core.wallet.api;

import com.aic.core.system.application.AuditService;
import com.aic.core.wallet.application.BlockchainIndexer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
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

    private final JdbcTemplate jdbc;
    private final BlockchainIndexer indexer;
    private final AuditService audit;

    public WalletController(JdbcTemplate jdbc, BlockchainIndexer indexer, AuditService audit) {
        this.jdbc = jdbc; this.indexer = indexer; this.audit = audit;
    }

    @GetMapping
    public Map<String,Object> get() {
        var rows = jdbc.queryForList("SELECT id,wallet_address,chain_id,network_name,native_symbol,last_scanned_block,last_balance,last_checked_at,updated_at FROM aic_wallet_config WHERE id=1");
        return Map.of("configured", !rows.isEmpty(), "wallet", rows.isEmpty() ? Map.of() : rows.getFirst(),
            "watchOnly", true, "signingEnabled", false);
    }

    @PutMapping
    public Map<String,Object> configure(@Valid @RequestBody WalletRequest request, Authentication auth) {
        String address = request.walletAddress().trim();
        if (!address.matches("(?i)^0x[0-9a-f]{40}$")) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "A valid EVM public address is required");
        if (request.chainId() <= 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "chainId must be positive");
        jdbc.update("""
            INSERT INTO aic_wallet_config(id,wallet_address,chain_id,network_name,native_symbol)
            VALUES (1,?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET wallet_address=EXCLUDED.wallet_address, chain_id=EXCLUDED.chain_id,
                network_name=EXCLUDED.network_name, native_symbol=EXCLUDED.native_symbol,
                last_scanned_block=NULL,last_balance=NULL,last_checked_at=NULL,updated_at=now()
            """, address, request.chainId(), request.networkName(), request.nativeSymbol().toUpperCase());
        audit.record(auth.getName(), "WATCH_ONLY_WALLET_CONFIGURED", "WALLET", UUID.randomUUID(),
            Map.of("address", address, "chainId", request.chainId(), "network", request.networkName()));
        return get();
    }

    @GetMapping("/transactions")
    public Map<String,Object> transactions() {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_blockchain_transactions ORDER BY block_number DESC,detected_at DESC LIMIT 300"));
    }

    @PostMapping("/refresh")
    public Map<String,Object> refresh(Authentication auth) {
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
