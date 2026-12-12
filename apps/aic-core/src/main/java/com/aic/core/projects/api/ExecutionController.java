package com.aic.core.projects.api;

import com.aic.core.system.application.AuditService;
import com.aic.core.wallet.application.BlockchainIndexer;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigInteger;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/execution-plans")
public class ExecutionController {
    public record PlanRequest(UUID opportunityId, UUID projectId, @NotBlank @Size(max=60) String actionType,
        @NotBlank @Size(max=100) String adapterKey, Map<String,Object> input, @NotBlank @Size(max=200) String idempotencyKey) {}
    public record ApprovalRequest(@NotBlank @Size(min=5,max=1000) String note) {}
    public record SubmitRequest(@NotBlank @Size(min=66,max=66) String txHash) {}
    private final JdbcTemplate jdbc; private final AuditService audit; private final BlockchainIndexer indexer; private final ObjectMapper mapper;
    private final boolean walletTransferEnabled;
    private final boolean securityEnabled;
    private final java.util.Set<Long> allowedWalletChainIds;
    public ExecutionController(JdbcTemplate jdbc, AuditService audit, BlockchainIndexer indexer, ObjectMapper mapper,
            @org.springframework.beans.factory.annotation.Value("${aic.wallet-transfer-enabled:false}") boolean walletTransferEnabled,
            @org.springframework.beans.factory.annotation.Value("${aic.wallet-allowed-chain-ids:11155111,80002,84532}") String allowedChainIds,
            @org.springframework.beans.factory.annotation.Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.audit = audit; this.indexer = indexer; this.mapper = mapper; this.walletTransferEnabled = walletTransferEnabled;
        this.allowedWalletChainIds = java.util.Arrays.stream(allowedChainIds.split(",")).map(String::trim).filter(v -> !v.isBlank()).map(Long::parseLong).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.securityEnabled = securityEnabled;
    }

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(@Valid @RequestBody PlanRequest request, Authentication auth) {
        requireOwner(auth);
        if (request.opportunityId() == null && request.projectId() == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "An opportunity or project is required");
        if (request.opportunityId() != null && jdbc.queryForList("SELECT id FROM aic_opportunities WHERE id=? AND status IN ('TESTED','APPROVED','CONVERTED')", request.opportunityId()).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Opportunity must pass testing before an execution plan can be created");
        if (request.projectId() != null && jdbc.queryForList("SELECT id FROM aic_projects WHERE id=?", request.projectId()).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found");
        String actionType = request.actionType().toUpperCase();
        String adapterKey = request.adapterKey().toUpperCase();
        if ("WALLET_NATIVE_TRANSFER".equals(actionType)) {
            if (!"METAMASK".equals(adapterKey)) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Native transfers must use the MetaMask adapter");
            requireVerifiedWallet();
            Map<String,Object> input = request.input() == null ? Map.of() : request.input();
            String recipient = String.valueOf(input.getOrDefault("toAddress", ""));
            String amountWei = String.valueOf(input.getOrDefault("amountWei", ""));
            long chainId = number(input.get("chainId"));
            if (!recipient.matches("(?i)^0x[0-9a-f]{40}$") || amountWei.isBlank() || !amountWei.matches("[0-9]{1,78}") || new BigInteger(amountWei).signum() <= 0)
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "A valid recipient and positive amount in wei are required");
            Map<String,Object> wallet = requireVerifiedWallet();
            if (chainId != ((Number) wallet.get("chain_id")).longValue()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Plan chain must match the verified MetaMask wallet network");
            if (!allowedWalletChainIds.contains(chainId)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This EVM chain is not in AIC_WALLET_ALLOWED_CHAIN_IDS");
        }
        UUID id = UUID.randomUUID();
        String inputJson;
        try { inputJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(request.input() == null ? Map.of() : request.input()); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalArgumentException("Invalid execution input", ex); }
        String requestHash = hash(request.opportunityId() + "|" + request.projectId() + "|" + actionType + "|" + adapterKey + "|" + inputJson);
        int inserted = jdbc.update("INSERT INTO aic_execution_plans(id,opportunity_id,project_id,action_type,adapter_key,input_json,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?::jsonb,?,?,?) ON CONFLICT (idempotency_key) DO NOTHING",
            id, request.opportunityId(), request.projectId(), request.actionType().toUpperCase(), request.adapterKey().toUpperCase(),
            inputJson, request.idempotencyKey(), requestHash, auth.getName());
        if (inserted == 0) {
            var existing = jdbc.queryForMap("SELECT * FROM aic_execution_plans WHERE idempotency_key=?", request.idempotencyKey());
            if (!requestHash.equals(existing.get("request_hash"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was reused with a different execution plan");
            return existing;
        }
        if ("WALLET_NATIVE_TRANSFER".equals(actionType)) jdbc.update("UPDATE aic_execution_plans SET dry_run=FALSE WHERE id=?", id);
        audit.record(auth.getName(), "EXECUTION_PLAN_CREATED", "EXECUTION_PLAN", id, Map.of("dryRun", !"WALLET_NATIVE_TRANSFER".equals(actionType), "actionType", actionType));
        return jdbc.queryForMap("SELECT * FROM aic_execution_plans WHERE id=?", id);
    }

    @PostMapping("/{id}/approve") @Transactional
    public Map<String,Object> approve(@PathVariable UUID id, @Valid @RequestBody ApprovalRequest request, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_execution_plans WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution plan not found");
        if ("APPROVED".equals(rows.getFirst().get("status"))) return rows.getFirst();
        if (!"PLANNED".equals(rows.getFirst().get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Plan is not awaiting approval");
        UUID approvalId = UUID.randomUUID();
        String approvalAction = "WALLET_NATIVE_TRANSFER".equals(planAction(rows.getFirst())) ? "WALLET_TRANSFER" : "DRY_RUN";
        jdbc.update("INSERT INTO aic_approvals(id,resource_type,resource_id,action,reason,status,decision_note,decided_at) VALUES (?,'EXECUTION_PLAN',?, ?,?,'APPROVED',?,now())",
            approvalId, id, approvalAction, request.note(), request.note());
        jdbc.update("UPDATE aic_execution_plans SET status='APPROVED',approval_id=?,approved_by=?,approved_at=now(),updated_at=now() WHERE id=?", approvalId, auth.getName(), id);
        audit.record(auth.getName(), "EXECUTION_PLAN_APPROVED", "EXECUTION_PLAN", id, Map.of("approvalId", approvalId.toString(), "action", approvalAction));
        return jdbc.queryForMap("SELECT * FROM aic_execution_plans WHERE id=?", id);
    }

    @PostMapping("/{id}/run") @Transactional
    public Map<String,Object> run(@PathVariable UUID id, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_execution_plans WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution plan not found");
        var plan = rows.getFirst();
        if ("DRY_RUN_COMPLETED".equals(plan.get("status"))) return plan;
        if (!"APPROVED".equals(plan.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Owner approval is required before dry run");
        if (!Boolean.TRUE.equals(plan.get("dry_run"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This plan requires an explicit MetaMask transaction, not the dry-run endpoint");
        Map<String,Object> result = Map.of("adapter", "DRY_RUN", "actionType", plan.get("action_type"), "validated", true,
            "sideEffectsPerformed", false, "message", "Plan validated. No external account, website, payment or client system was contacted.");
        jdbc.update("UPDATE aic_execution_plans SET status='DRY_RUN_COMPLETED',result_json=?::jsonb,executed_at=now(),updated_at=now() WHERE id=?",
            writeJson(result), id);
        audit.record(auth.getName(), "EXECUTION_DRY_RUN_COMPLETED", "EXECUTION_PLAN", id, result);
        return jdbc.queryForMap("SELECT * FROM aic_execution_plans WHERE id=?", id);
    }


    @PostMapping("/{id}/submit") @Transactional
    public Map<String,Object> submitWalletTransfer(@PathVariable UUID id, @Valid @RequestBody SubmitRequest request, Authentication auth) {
        requireOwner(auth);
        if (!walletTransferEnabled) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Native wallet transfers are disabled; set AIC_WALLET_TRANSFER_ENABLED=true after testnet validation");
        if (!request.txHash().matches("(?i)^0x[0-9a-f]{64}$")) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid transaction hash");
        var rows = jdbc.queryForList("SELECT * FROM aic_execution_plans WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution plan not found");
        var plan = rows.getFirst();
        if ("SUBMITTED".equals(plan.get("status")) || "CONFIRMED".equals(plan.get("status"))) {
            if (request.txHash().equalsIgnoreCase(String.valueOf(plan.get("tx_hash")))) return plan;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A different transaction is already linked to this plan");
        }
        if (!"APPROVED".equals(plan.get("status")) || !"WALLET_NATIVE_TRANSFER".equals(plan.get("action_type")) || !"METAMASK".equals(plan.get("adapter_key")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An approved MetaMask native-transfer plan is required");
        Map<String,Object> wallet = requireVerifiedWallet();
        Map<String,Object> input = readInput(id);
        String from = String.valueOf(wallet.get("wallet_address"));
        String to = String.valueOf(input.get("toAddress"));
        BigInteger amountWei = new BigInteger(String.valueOf(input.get("amountWei")));
        long chainId = number(input.get("chainId"));
        if (chainId != ((Number) wallet.get("chain_id")).longValue() || !allowedWalletChainIds.contains(chainId))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Wallet network is no longer allowed for this transfer plan");
        if (!to.matches("(?i)^0x[0-9a-f]{40}$") || amountWei.signum() <= 0)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Approved transfer plan contains invalid recipient or amount");
        Map<String,Object> verification;
        try { verification = indexer.verifyNativeTransfer(request.txHash(), from, to, amountWei, chainId); }
        catch (IllegalStateException ex) { verification = Map.of("verified", false, "status", "RPC_VERIFICATION_PENDING"); }
        boolean verified = Boolean.TRUE.equals(verification.get("verified"));
        jdbc.update("UPDATE aic_execution_plans SET status='SUBMITTED',side_effects_performed=TRUE,tx_hash=?,chain_id=?,from_address=?,to_address=?,value_wei=?,submitted_at=now(),executed_at=now(),updated_at=now(),result_json=?::jsonb WHERE id=?",
            request.txHash(), chainId, from, to, amountWei, writeJson(Map.of("adapter","METAMASK","txHash",request.txHash(),"status",verified ? "SUBMITTED" : "PENDING_RPC_VERIFICATION","ownerConfirmedInWallet",true,"rpcVerified",verified)), id);
        audit.record(auth.getName(), "WALLET_TRANSFER_SUBMITTED", "EXECUTION_PLAN", id, Map.of("txHash", request.txHash(), "chainId", chainId));
        return jdbc.queryForMap("SELECT * FROM aic_execution_plans WHERE id=?", id);
    }

    @PostMapping("/{id}/confirm") @Transactional
    public Map<String,Object> confirmWalletTransfer(@PathVariable UUID id, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_execution_plans WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution plan not found");
        var plan = rows.getFirst();
        if ("CONFIRMED".equals(plan.get("status")) || "REVERTED".equals(plan.get("status"))) return plan;
        if (!"SUBMITTED".equals(plan.get("status")) || plan.get("tx_hash") == null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No submitted wallet transaction exists for this plan");
        Map<String,Object> receipt;
        try { receipt = indexer.transactionReceipt(String.valueOf(plan.get("tx_hash"))); }
        catch (IllegalStateException ex) { return Map.of("id", id, "status", "PENDING", "verificationRequired", true); }
        Map<String,Object> input = readInput(id);
        try {
            Map<String,Object> verification = indexer.verifyNativeTransfer(String.valueOf(plan.get("tx_hash")),
                String.valueOf(plan.get("from_address")), String.valueOf(plan.get("to_address")),
                new BigInteger(String.valueOf(plan.get("value_wei"))), number(input.get("chainId")));
            if (!Boolean.TRUE.equals(verification.get("verified"))) return Map.of("id", id, "status", "PENDING", "txHash", String.valueOf(plan.get("tx_hash")));
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
        }
        String status = String.valueOf(receipt.get("status"));
        if ("PENDING".equals(status)) return Map.of("id", id, "status", "PENDING", "txHash", String.valueOf(plan.get("tx_hash")));
        jdbc.update("UPDATE aic_execution_plans SET status=?,result_json=?::jsonb,updated_at=now() WHERE id=?",
            status, writeJson(Map.of("adapter","METAMASK","txHash",plan.get("tx_hash"),"receipt",receipt)), id);
        audit.record(auth.getName(), "WALLET_TRANSFER_" + status, "EXECUTION_PLAN", id, Map.of("txHash", String.valueOf(plan.get("tx_hash"))));
        return jdbc.queryForMap("SELECT * FROM aic_execution_plans WHERE id=?", id);
    }

    private Map<String,Object> requireVerifiedWallet() {
        var rows = jdbc.queryForList("SELECT * FROM aic_wallet_config WHERE id=1 AND ownership_verified_at IS NOT NULL");
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Connect and verify MetaMask before creating a wallet transfer");
        return rows.getFirst();
    }
    private Map<String,Object> readInput(UUID id) {
        try { return mapper.readValue(jdbc.queryForObject("SELECT input_json::text FROM aic_execution_plans WHERE id=?", String.class, id), new TypeReference<>() {}); }
        catch (Exception ex) { throw new IllegalStateException("Unable to read execution plan input", ex); }
    }
    private long number(Object value) {
        try { return Long.parseLong(String.valueOf(value)); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid chainId"); }
    }
    private String planAction(Map<String,Object> plan) { return String.valueOf(plan.get("action_type")); }

    @GetMapping public Map<String,Object> list(@RequestParam(defaultValue="ALL") String status, Authentication auth) {
        requireOwner(auth);
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_execution_plans WHERE (?='ALL' OR status=?) ORDER BY created_at DESC LIMIT 200", status.toUpperCase(), status.toUpperCase()));
    }
    private void requireOwner(Authentication auth) {
        if (!securityEnabled) return;
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName()) ||
                auth.getAuthorities().stream().noneMatch(a -> "ROLE_OWNER".equals(a.getAuthority())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Owner authentication is required");
    }
    private String writeJson(Object value) { try { return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value); } catch (Exception ex) { throw new IllegalStateException(ex); } }
    private String hash(String value) { try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); } catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); } }
}
