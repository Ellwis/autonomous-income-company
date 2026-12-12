"use client";

import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import { QRCodeSVG } from "qrcode.react";

type AnyRecord = Record<string, any>;
declare global {
  interface Window {
    ethereum?: { request(args: { method: string; params?: unknown[] }): Promise<unknown> };
  }
}
type Tab = "overview" | "opportunities" | "approvals" | "projects" | "finance" | "execution" | "agents" | "missions" | "tasks" | "optimization" | "engineering" | "wallet" | "email" | "settings";

async function api<T = AnyRecord>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(`/api/aic/${path.replace(/^\//, "")}`, {
    ...init,
    credentials: "same-origin",
    cache: "no-store",
    headers: { "Content-Type": "application/json", ...(init.headers || {}) },
  });
  const body = response.status === 204 ? null : await response.json().catch(() => null);
  if (!response.ok) {
    const message = body?.error?.message || body?.message || `Request failed (${response.status})`;
    throw new Error(message);
  }
  return body as T;
}

function decimalToWei(value: string) {
  const normalized = value.trim();
  if (!/^\d+(\.\d{1,18})?$/.test(normalized)) throw new Error("Enter a positive amount with up to 18 decimal places.");
  const [whole, fraction = ""] = normalized.split(".");
  return (BigInt(whole) * (BigInt(10) ** BigInt(18)) + BigInt((fraction + "0".repeat(18)).slice(0, 18))).toString();
}

function money(value: unknown, currency = "USD") {
  const amount = Number(value || 0);
  try {
    return new Intl.NumberFormat("en-US", { style: "currency", currency, maximumFractionDigits: 2 }).format(amount);
  } catch {
    return `${amount.toFixed(2)} ${currency}`;
  }
}

function label(value: unknown) {
  return String(value || "—").replaceAll("_", " ").toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase());
}

function date(value: unknown) {
  if (!value) return "—";
  const parsed = new Date(String(value));
  return Number.isNaN(parsed.getTime()) ? String(value) : parsed.toLocaleString();
}

function Badge({ children }: { children: React.ReactNode }) {
  return <span className="badge">{children}</span>;
}

export default function Home() {
  const [authenticated, setAuthenticated] = useState(false);
  const [authenticationEnabled, setAuthenticationEnabled] = useState(true);
  const [authMode, setAuthMode] = useState<"setup" | "login">("setup");
  const [authEmail, setAuthEmail] = useState("owner@localhost");
  const [authPassword, setAuthPassword] = useState("");
  const [totpCode, setTotpCode] = useState("");
  const [setupRequired, setSetupRequired] = useState(true);
  const [setupMfa, setSetupMfa] = useState<AnyRecord | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [tab, setTab] = useState<Tab>("overview");
  const [me, setMe] = useState<AnyRecord | null>(null);
  const [overview, setOverview] = useState<AnyRecord | null>(null);
  const [opportunities, setOpportunities] = useState<AnyRecord[]>([]);
  const [opportunitySources, setOpportunitySources] = useState<AnyRecord[]>([]);
  const [executionPlans, setExecutionPlans] = useState<AnyRecord[]>([]);
  const [paymentRecords, setPaymentRecords] = useState<AnyRecord[]>([]);
  const [behaviorProfiles, setBehaviorProfiles] = useState<AnyRecord[]>([]);
  const [newTransfer, setNewTransfer] = useState({ projectId: "", toAddress: "", amount: "" });
  const [newPayment, setNewPayment] = useState({ projectId: "", provider: "FIVERR", amount: "", currency: "USD" });
  const [selectedPaymentId, setSelectedPaymentId] = useState("");
  const [paymentReceipt, setPaymentReceipt] = useState({ providerReference: "", evidenceUrl: "", evidenceNote: "" });
  const [autoResearchResults, setAutoResearchResults] = useState<Record<string, AnyRecord>>({});
  const [approvals, setApprovals] = useState<AnyRecord[]>([]);
  const [projects, setProjects] = useState<AnyRecord[]>([]);
  const [agents, setAgents] = useState<AnyRecord[]>([]);
  const [agentRegistry, setAgentRegistry] = useState<Record<string, AnyRecord>>({});
  const [agentActivity, setAgentActivity] = useState<Record<string, AnyRecord>>({});
  const [agentResults, setAgentResults] = useState<Record<string, AnyRecord>>({});
  const [showJobListings, setShowJobListings] = useState(false);
  const [tasks, setTasks] = useState<AnyRecord[]>([]);
  const [income, setIncome] = useState<AnyRecord[]>([]);
  const [expenses, setExpenses] = useState<AnyRecord[]>([]);
  const [finance, setFinance] = useState<AnyRecord | null>(null);
  const [wallet, setWallet] = useState<AnyRecord | null>(null);
  const [transactions, setTransactions] = useState<AnyRecord[]>([]);
  const [emails, setEmails] = useState<AnyRecord[]>([]);
  const [systemStatus, setSystemStatus] = useState<AnyRecord | null>(null);
  const [scoutStatus, setScoutStatus] = useState<AnyRecord | null>(null);
  const [missions, setMissions] = useState<AnyRecord[]>([]);
  const [agentPerformance, setAgentPerformance] = useState<AnyRecord[]>([]);
  const [recommendations, setRecommendations] = useState<AnyRecord[]>([]);
  const [engineeringIssues, setEngineeringIssues] = useState<AnyRecord[]>([]);
  const [gitOperations, setGitOperations] = useState<AnyRecord[]>([]);
  const [newMission, setNewMission] = useState({ title: "", description: "" });
  const [newEngineeringIssue, setNewEngineeringIssue] = useState({
    title: "", description: "", severity: "MEDIUM", category: "BUG", repository: "", filePath: "",
  });
  const [newOpportunity, setNewOpportunity] = useState({
    title: "", description: "", sourceName: "MANUAL", sourceUrl: "",
    category: "SOFTWARE_DEVELOPMENT", budgetMin: "", budgetMax: "", currency: "USD",
  });
  const [newProject, setNewProject] = useState({ clientName: "", title: "", description: "", contractAmount: "", currency: "USD", dueDate: "" });
  const [newIncome, setNewIncome] = useState({ sourceName: "Freelance project", description: "", amount: "", currency: "USD", status: "RECEIVED" });
  const [newExpense, setNewExpense] = useState({ category: "TOOLS", description: "", amount: "", currency: "USD" });
  const [newWallet, setNewWallet] = useState({ walletAddress: "", chainId: "1", networkName: "Ethereum Mainnet", nativeSymbol: "ETH" });
  const [workItemDraft, setWorkItemDraft] = useState<Record<string, string>>({});

  const visibleOpportunities = opportunities.filter((opportunity) =>
    showJobListings || !["REMOTIVE", "HIMALAYAS", "REMOTEOK", "ARBEITNOW"].includes(opportunity.source_name)
  );

  const loadAgentResult = async (taskId: string) => {
    try {
      const task = await api<AnyRecord>(`/tasks/${taskId}`);
      const result = task.result_json?.value ?? task.result_json;
      const parsed = typeof result === "string" ? JSON.parse(result) : result;
      setAgentResults((current) => ({ ...current, [taskId]: parsed || {} }));
    } catch {
      setError("Agent result unavailable");
    }
  };

  useEffect(() => {
    if (!authenticated || (tab !== "agents" && tab !== "opportunities")) return;
    let active = true;
    let pending = false;
    const update = async () => {
      if (pending) return;
      pending = true;
      const results = await Promise.allSettled([
        api<AnyRecord>("/scout/status"),
        ...(tab === "agents"
          ? [api<AnyRecord>("/agent-registry"), api<AnyRecord>("/agent-activity")]
          : [api<AnyRecord>("/opportunities?page=0&size=100")]),
      ]);
      pending = false;
      if (!active) return;
      if (results[0]?.status === "fulfilled") setScoutStatus(results[0].value);
      if (tab === "agents") {
        if (results[1]?.status === "fulfilled") {
          setAgentRegistry(Object.fromEntries((results[1].value.data || []).map((agent: AnyRecord) => [agent.agentKey, agent])));
        }
        if (results[2]?.status === "fulfilled") {
          setAgentActivity(Object.fromEntries((results[2].value.data || []).map((task: AnyRecord) => [task.agent_key, task])));
        }
      } else if (results[1]?.status === "fulfilled") {
        setOpportunities(results[1].value.data || []);
      }
    };
    void update();
    const interval = window.setInterval(update, 8000);
    return () => { active = false; window.clearInterval(interval); };
  }, [authenticated, tab]);

  const refresh = useCallback(async () => {
    const results = await Promise.allSettled([
      api<AnyRecord>("/dashboard/overview"),
      api<AnyRecord>("/opportunities?page=0&size=100"),
      api<AnyRecord>("/approvals?status=PENDING"),
      api<AnyRecord>("/projects"),
      api<AnyRecord>("/agents"),
      api<AnyRecord>("/tasks?page=0&size=100"),
      api<AnyRecord>("/finance/income"),
      api<AnyRecord>("/finance/expenses"),
      api<AnyRecord>("/finance/summary"),
      api<AnyRecord>("/wallet"),
      api<AnyRecord>("/wallet/transactions"),
      api<AnyRecord>("/notifications"),
      api<AnyRecord>("/system/status"),
      api<AnyRecord>("/missions"),
      api<AnyRecord>("/agents/performance"),
      api<AnyRecord>("/agents/optimization-recommendations?status=PROPOSED"),
      api<AnyRecord>("/engineering/issues"),
      api<AnyRecord>("/engineering/git/operations"),
      api<AnyRecord>("/scout/status"),
      api<AnyRecord>("/opportunity-sources"),
      api<AnyRecord>("/execution-plans"),
      api<AnyRecord>("/finance/payments"),
      api<AnyRecord>("/agents/learning/profiles"),
    ]);
    const value = (index: number) => results[index].status === "fulfilled" ? results[index].value : null;
    setOverview(value(0));
    setOpportunities(value(1)?.data || []);
    setApprovals(value(2)?.data || []);
    setProjects(value(3)?.data || []);
    setAgents(value(4)?.data || []);
    setTasks(value(5)?.data || []);
    setIncome(value(6)?.data || []);
    setExpenses(value(7)?.data || []);
    setFinance(value(8));
    setWallet(value(9));
    setTransactions(value(10)?.data || []);
    setEmails(value(11)?.data || []);
    setSystemStatus(value(12));
    setMissions(value(13)?.data || []);
    setAgentPerformance(value(14)?.agents || []);
    setRecommendations(value(15)?.data || []);
    setEngineeringIssues(value(16)?.data || []);
    setGitOperations(value(17)?.data || []);
    setScoutStatus(value(18));
    setOpportunitySources(value(19)?.data || []);
    setExecutionPlans(value(20)?.data || []);
    setPaymentRecords(value(21)?.data || []);
    setBehaviorProfiles(value(22)?.data || []);
  }, []);

  useEffect(() => {
    let active = true;
    Promise.all([
      api<AnyRecord>("/auth/status"),
      api<AnyRecord>("/auth/me").catch(() => null),
    ])
      .then(async ([status, user]) => {
        if (!active) return;
        setAuthenticationEnabled(status?.authenticationEnabled !== false);
        const needsSetup = Boolean(status?.setupRequired);
        setSetupRequired(needsSetup);
        setAuthMode(needsSetup ? "setup" : "login");
        if (status?.authenticationEnabled === false) {
          setMe(null);
          setAuthenticated(true);
          await refresh();
        } else if (user) {
          setMe(user);
          setAuthenticated(true);
          await refresh();
        } else {
          setAuthenticated(false);
        }
      })
      .catch(() => {
        if (active) setAuthenticated(false);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => { active = false; };
  }, [refresh]);

  const perform = async (action: () => Promise<unknown>, successMessage?: string) => {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
      if (successMessage) setNotice(successMessage);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Something went wrong");
    } finally {
      setBusy(false);
    }
  };

  const authenticate = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true); setError(""); setNotice("");
    try {
      if (authMode === "setup") {
        const result = await api<AnyRecord>("/auth/setup", {
          method: "POST",
          body: JSON.stringify({ email: authEmail, password: authPassword }),
        });
        setSetupMfa({ secret: result.mfaSecret, uri: result.otpAuthUri });
        setSetupRequired(false);
        setAuthMode("login");
        setAuthPassword("");
        setTotpCode("");
        setNotice("Owner account created. Add the one-time TOTP secret to your authenticator app, then sign in with its current 6-digit code.");
      } else {
        await api<AnyRecord>("/auth/login", {
          method: "POST",
          body: JSON.stringify({ email: authEmail, password: authPassword, totpCode }),
        });
        const user = await api<AnyRecord>("/auth/me");
        setMe(user);
        setAuthenticated(true);
        setAuthPassword("");
        setTotpCode("");
        setSetupMfa(null);
        setNotice("Welcome back.");
        await refresh();
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "Authentication failed");
    } finally {
      setBusy(false);
    }
  };

  const logout = async () => {
    await perform(async () => {
      await api("/auth/logout", { method: "POST", body: "{}" });
      setAuthenticated(false);
      setMe(null);
    }, "Logged out");
  };

  const submitMission = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      await api("/missions", {
        method: "POST",
        body: JSON.stringify(newMission),
        headers: { "Idempotency-Key": `mission-${crypto.randomUUID()}` },
      });
      setNewMission({ title: "", description: "" });
    }, "Mission queued for CEO planning.");
  };

  const submitEngineeringIssue = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      await api("/engineering/issues", {
        method: "POST",
        body: JSON.stringify(newEngineeringIssue),
      });
      setNewEngineeringIssue({ title: "", description: "", severity: "MEDIUM", category: "BUG", repository: "", filePath: "" });
    }, "Engineering issue recorded.");
  };

  const runOpportunityScout = async () => {
    setBusy(true); setError(""); setNotice("");
    try {
      const result = await api<AnyRecord>("/scout/run", { method: "POST", body: "{}" });
      const added = Number(result?.candidates_new || 0);
      setNotice(`AI Scout finished: ${label(result?.status)} · ${added} new opportunities · ${label(result?.mode)} screening.`);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Opportunity discovery failed");
    } finally {
      setBusy(false);
    }
  };

  const createPaymentExpectation = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      if (!newPayment.projectId) throw new Error("Select the project related to this payment.");
      const idempotencyKey = `payment-${crypto.randomUUID()}`;
      await api("/finance/payments", { method: "POST", body: JSON.stringify({
        projectId: newPayment.projectId, opportunityId: null, provider: newPayment.provider,
        amount: newPayment.amount, currency: newPayment.currency, idempotencyKey,
      }) });
      setNewPayment({ projectId: "", provider: "FIVERR", amount: "", currency: "USD" });
    }, "Expected payment recorded. It is not counted as realized income until receipt evidence is recorded.");
  };

  const recordPaymentReceipt = async (event: FormEvent) => {
    event.preventDefault();
    if (!selectedPaymentId) return;
    await perform(async () => {
      await api(`/finance/payments/${selectedPaymentId}/receive`, { method: "POST", body: JSON.stringify(paymentReceipt) });
      setSelectedPaymentId("");
      setPaymentReceipt({ providerReference: "", evidenceUrl: "", evidenceNote: "" });
    }, "Receipt recorded and one realized-income entry created.");
  };

  const createWalletTransferPlan = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      if (!wallet?.ownershipVerified) throw new Error("Connect and verify MetaMask first.");
      if (!newTransfer.projectId) throw new Error("Select a project for this transfer record.");
      if (!/^0x[a-fA-F0-9]{40}$/.test(newTransfer.toAddress)) throw new Error("Enter a valid recipient wallet address.");
      const amountWei = decimalToWei(newTransfer.amount);
      if (BigInt(amountWei) <= BigInt(0)) throw new Error("Transfer amount must be greater than zero.");
      const idempotencyKey = `wallet-transfer-${crypto.randomUUID()}`;
      await api("/execution-plans", {
        method: "POST",
        headers: { "Idempotency-Key": idempotencyKey },
        body: JSON.stringify({
          projectId: newTransfer.projectId,
          opportunityId: null,
          actionType: "WALLET_NATIVE_TRANSFER",
          adapterKey: "METAMASK",
          input: { toAddress: newTransfer.toAddress, amountWei, chainId: Number(wallet.wallet.chain_id), amount: newTransfer.amount, asset: wallet.wallet.native_symbol },
          idempotencyKey,
        }),
      });
      setNewTransfer({ projectId: "", toAddress: "", amount: "" });
    }, "Transfer plan created. Approve it before MetaMask can be asked to send anything.");
  };

  const approveExecutionPlan = async (plan: AnyRecord) => perform(() => api(`/execution-plans/${plan.id}/approve`, {
    method: "POST", body: JSON.stringify({ note: "Owner approved this specific transfer plan. Final transaction approval remains in MetaMask." }),
  }), "Plan approved. MetaMask confirmation is still required.");

  const sendExecutionPlan = async (plan: AnyRecord) => {
    setBusy(true); setError(""); setNotice("");
    try {
      if (!window.ethereum) throw new Error("MetaMask is not available in this browser.");
      if (!wallet?.ownershipVerified) throw new Error("The configured MetaMask wallet is not verified.");
      const input = typeof plan.input_json === "string" ? JSON.parse(plan.input_json) : plan.input_json;
      const accounts = await window.ethereum.request({ method: "eth_requestAccounts" }) as string[];
      const from = accounts?.[0];
      if (!from || from.toLowerCase() !== String(wallet.wallet.wallet_address).toLowerCase()) throw new Error("Select the same verified MetaMask account before sending.");
      const chainHex = await window.ethereum.request({ method: "eth_chainId" }) as string;
      if (Number(BigInt(chainHex)) !== Number(input.chainId)) throw new Error("Switch MetaMask to the network selected when this plan was created.");
      const accepted = window.confirm(`Send ${input.amount} ${input.asset} to ${input.toAddress}?

MetaMask will open for final confirmation. This transaction may be irreversible.`);
      if (!accepted) return;
      const txHash = await window.ethereum.request({ method: "eth_sendTransaction", params: [{
        from, to: input.toAddress, value: `0x${BigInt(input.amountWei).toString(16)}`,
      }] }) as string;
      await api(`/execution-plans/${plan.id}/submit`, { method: "POST", body: JSON.stringify({ txHash }) });
      setNotice(`MetaMask submitted transaction ${txHash}. AIC is checking it against the approved plan.`);
      await refresh();
    } catch (e) {
      const code = (e as { code?: number })?.code;
      setError(code === 4001 ? "You rejected the MetaMask transaction." : e instanceof Error ? e.message : "Wallet transaction failed.");
    } finally { setBusy(false); }
  };

  const confirmExecutionPlan = async (plan: AnyRecord) => perform(() => api(`/execution-plans/${plan.id}/confirm`, { method: "POST", body: "{}" }), "Transaction receipt checked.");

  const submitOpportunity = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      const created = await api<AnyRecord>("/opportunities", {
        method: "POST",
        body: JSON.stringify({
          ...newOpportunity,
          budgetMin: newOpportunity.budgetMin ? Number(newOpportunity.budgetMin) : null,
          budgetMax: newOpportunity.budgetMax ? Number(newOpportunity.budgetMax) : null,
        }),
      });
      await api(`/opportunities/${created.id}/analyze`, { method: "POST", body: "{}" });
      setNewOpportunity({ title: "", description: "", sourceName: "MANUAL", sourceUrl: "", category: "SOFTWARE_DEVELOPMENT", budgetMin: "", budgetMax: "", currency: "USD" });
      setTab("opportunities");
    }, "Opportunity saved. AI analysis has been queued.");
  };

  const createProject = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      await api("/projects", { method: "POST", body: JSON.stringify({
        ...newProject,
        contractAmount: Number(newProject.contractAmount || 0),
        dueDate: newProject.dueDate || null,
      }) });
      setNewProject({ clientName: "", title: "", description: "", contractAmount: "", currency: "USD", dueDate: "" });
      setTab("projects");
    }, "Project created.");
  };

  const submitIncome = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      await api("/finance/income", { method: "POST", body: JSON.stringify({
        ...newIncome, amount: Number(newIncome.amount), opportunityId: null, projectId: null,
      }) });
      setNewIncome({ sourceName: "Freelance project", description: "", amount: "", currency: "USD", status: "RECEIVED" });
    }, "Income record saved.");
  };

  const submitExpense = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      await api("/finance/expenses", { method: "POST", body: JSON.stringify({ ...newExpense, amount: Number(newExpense.amount), projectId: null }) });
      setNewExpense({ category: "TOOLS", description: "", amount: "", currency: "USD" });
    }, "Expense record saved.");
  };

  const connectMetaMask = async () => {
    setBusy(true); setError(""); setNotice("");
    try {
      if (!window.ethereum) throw new Error("MetaMask was not detected. Install or unlock the MetaMask browser extension first.");
      const accounts = await window.ethereum.request({ method: "eth_requestAccounts" }) as string[];
      const address = accounts?.[0];
      if (!address || !/^0x[a-fA-F0-9]{40}$/.test(address)) throw new Error("MetaMask did not return a valid public address.");
      const chainHex = await window.ethereum.request({ method: "eth_chainId" }) as string;
      const chainId = Number(BigInt(chainHex));
      const networks: Record<number, { name: string; symbol: string }> = {
        1: { name: "Ethereum Mainnet", symbol: "ETH" },
        11155111: { name: "Sepolia Testnet", symbol: "ETH" },
        137: { name: "Polygon", symbol: "POL" },
        80002: { name: "Polygon Amoy Testnet", symbol: "POL" },
        42161: { name: "Arbitrum One", symbol: "ETH" },
        10: { name: "Optimism", symbol: "ETH" },
        8453: { name: "Base", symbol: "ETH" },
        84532: { name: "Base Sepolia Testnet", symbol: "ETH" },
      };
      const network = networks[chainId] || { name: `EVM Chain ${chainId}`, symbol: "ETH" };
      const challenge = await api<AnyRecord>("/wallet/challenge", {
        method: "POST", body: JSON.stringify({ walletAddress: address }),
      });
      const messageHex = `0x${Array.from(new TextEncoder().encode(challenge.message), (byte) => byte.toString(16).padStart(2, "0")).join("")}`;
      const signature = await window.ethereum.request({ method: "personal_sign", params: [messageHex, address] }) as string;
      await api("/wallet/verify", {
        method: "POST",
        body: JSON.stringify({ challengeId: challenge.challengeId, walletAddress: address, signature, chainId, networkName: network.name, nativeSymbol: network.symbol }),
      });
      setNewWallet({ walletAddress: address, chainId: String(chainId), networkName: network.name, nativeSymbol: network.symbol });
      setNotice("MetaMask connected. Wallet ownership verified. AIC has watch-only access; no transfer was requested.");
      await refresh();
    } catch (e) {
      const code = (e as { code?: number })?.code;
      setError(code === 4001 ? "You rejected the MetaMask request." : e instanceof Error ? e.message : "MetaMask connection failed.");
    } finally { setBusy(false); }
  };

  const nav: { key: Tab; title: string; icon: string }[] = [
    { key: "overview", title: "Overview", icon: "⌂" },
    { key: "opportunities", title: "Opportunities", icon: "◎" },
    { key: "approvals", title: "Approvals", icon: "◇" },
    { key: "projects", title: "Projects", icon: "▣" },
    { key: "finance", title: "Finance", icon: "＄" },
    { key: "execution", title: "Execution Engine", icon: "⇧" },
    { key: "agents", title: "AI Workforce", icon: "✳" },
    { key: "missions", title: "Missions", icon: "⌘" },
    { key: "tasks", title: "Tasks", icon: "≡" },
    { key: "optimization", title: "Self Improvement", icon: "↗" },
    { key: "engineering", title: "Engineering", icon: "⌁" },
    { key: "wallet", title: "Treasury", icon: "◈" },
    { key: "email", title: "Email Logs", icon: "✉" },
    { key: "settings", title: "Settings", icon: "⚙" },
  ];

  const activeTabTitle = useMemo(() => nav.find((item) => item.key === tab)?.title || "Overview", [tab]);

  if (loading) return <main className="auth-shell"><div className="loader">Loading AIC Core…</div></main>;

  if (!authenticated) {
    return (
      <main className="auth-shell">
        <div className="auth-card">
          <div className="brand auth-brand">AIC<span>.</span></div>
          <p className="eyebrow">AUTONOMOUS INCOME COMPANY</p>
          <h1>{authMode === "setup" ? "Create owner access" : "Welcome back"}</h1>
          <p className="muted">{authMode === "setup"
            ? "First run only. Create the owner account and enroll a six-digit authenticator."
            : "Sign in with your password and current authenticator code."}</p>
          {setupMfa && <div className="notice-box mfa-setup">
            <strong>Scan this QR code with Google Authenticator</strong>
            <p>Open Google Authenticator, tap <b>+</b>, choose <b>Scan a QR code</b>, then point your phone at this code.</p>
            <div className="mfa-qr-frame">
              <QRCodeSVG
                value={setupMfa.uri}
                size={224}
                level="M"
                includeMargin
                title="AIC Google Authenticator enrollment QR code"
                aria-label="Scan this QR code to add AIC to Google Authenticator"
              />
            </div>
            <p className="mfa-qr-caption">Can't scan it? Add an account manually and enter this setup key:</p>
            <code>{setupMfa.secret}</code>
            <p>The QR code and key are shown only during this one-time setup session. Save the account in your authenticator before leaving this page.</p>
          </div>}
          <form onSubmit={authenticate} className="stack">
            <label>Email<input type="email" autoComplete="username" required value={authEmail} onChange={(e) => setAuthEmail(e.target.value)} /></label>
            <label>Password<input type="password" autoComplete={authMode === "setup" ? "new-password" : "current-password"} minLength={authMode === "setup" ? 14 : 1} required value={authPassword} onChange={(e) => setAuthPassword(e.target.value)} /></label>
            {authMode === "setup" && <small className="muted">Use at least 14 characters. Initial setup can only succeed once.</small>}
            {authMode === "login" && <label>Authenticator code<input inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required value={totpCode} onChange={(e) => setTotpCode(e.target.value.replace(/\D/g, "").slice(0, 6))} placeholder="123456" /></label>}
            <button className="primary full" disabled={busy}>{busy ? "Please wait…" : authMode === "setup" ? "Create owner & enroll MFA" : "Sign in securely"}</button>
          </form>
          {setupRequired && <button className="link-button" onClick={() => { setError(""); setAuthMode(authMode === "setup" ? "login" : "setup"); }}>
            {authMode === "setup" ? "Already initialized? Sign in" : "First run? Create owner account"}
          </button>}
          {error && <div className="alert error">{error}</div>}
          <div className="auth-foot">Private owner workspace · External actions require explicit approval</div>
        </div>
      </main>
    );
  }

  return (
    <main className="app-shell">
      <aside className="sidebar">
        <a className="brand" href="/">AIC<span>.</span></a>
        <div className="side-caption">COMPANY WORKSPACE</div>
        <div className="side-mode"><i /> LOCAL DEMO · EXECUTION OFF</div>
        <nav>
          {nav.map((item) => (
            <button key={item.key} className={tab === item.key ? "nav-item active" : "nav-item"} onClick={() => setTab(item.key)}>
              <span>{item.icon}</span>{item.title}
              {item.key === "approvals" && approvals.length > 0 && <b>{approvals.length}</b>}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="user-chip"><div className="avatar">O</div><div><strong>Owner</strong><small>{me?.email || "AIC Owner"}</small></div></div>
          {authenticationEnabled && <button className="logout" onClick={logout}>Sign out ↗</button>}
        </div>
      </aside>

      <section className="main-area">
        <header className="topbar">
          <div><p className="eyebrow">AIC / CONTROL CENTER</p><h2>{activeTabTitle}</h2></div>
          <div className="top-actions"><Badge>DEMO MODE</Badge><button className="secondary small" onClick={() => perform(refresh, "Data refreshed")}>↻ Refresh</button></div>
        </header>

        {error && <div className="alert error">{error}<button onClick={() => setError("")}>×</button></div>}
        {notice && <div className="alert success">{notice}<button onClick={() => setNotice("")}>×</button></div>}

        {tab === "overview" && (
          <>
            <div className="hero-panel">
              <div><p className="eyebrow">SYSTEM STATUS · PHASE 2 FOUNDATION EXTENSION</p><h1>Build income.<br/><span>With control.</span></h1>
                <p className="muted">AI Scout searches public opportunity feeds, ranks relevant leads and keeps the pipeline updated. Owner review is required before any application or paid work. Marketplace actions remain disabled; native wallet transfers require separate owner approval in MetaMask.</p>
              </div>
              <div className="hero-orb"><span>AI</span><small>CONTROLLED<br/>AUTONOMY</small></div>
            </div>
            <div className="metric-grid">
              <Metric title="Active Agents" value={overview?.activeAgents ?? 0} note="Registered agent roles" />
              <Metric title="Opportunities" value={overview?.opportunities ?? 0} note="AI-discovered and owner-reviewed" />
              <Metric title="Pending Tasks" value={overview?.pendingTasks ?? 0} note="Queued or running" />
              <Metric title="Approvals" value={overview?.pendingApprovals ?? 0} note="Waiting for your decision" />
              <Metric title="Active Projects" value={overview?.activeProjects ?? 0} note="In delivery" />
              <Metric title="Verified Opportunities" value={overview?.verifiedOpportunities ?? 0} note="Approved lifecycle states" />
            </div>
            <div className="two-col">
              <section className="panel"><div className="panel-head"><div><p className="eyebrow">FINANCE</p><h3>Income by currency</h3></div><button className="link-button" onClick={() => setTab("finance")}>Open finance →</button></div>
                {(overview?.incomeByCurrency || []).length === 0 ? <Empty text="No income recorded yet."/> : <div className="list">{(overview?.incomeByCurrency || []).map((row: AnyRecord) => <div className="list-row" key={row.currency}><span>{row.currency} received</span><strong>{money(row.received,row.currency)}</strong></div>)}</div>}
              </section>
              <section className="panel"><div className="panel-head"><div><p className="eyebrow">NEXT ACTIONS</p><h3>Owner attention</h3></div></div>
                <div className="action-list">
                  <button onClick={runOpportunityScout} disabled={busy}>◎ Run AI opportunity scan <span>Search public job feeds now</span></button>
                  <button onClick={() => setTab("approvals")}>◇ Review approvals <span>{approvals.length} waiting</span></button>
                  <button onClick={() => setTab("finance")}>＄ Record an income <span>Keep realized money auditable</span></button>
                </div>
              </section>
            </div>
          </>
        )}

        {tab === "opportunities" && (
          <div className="content-grid">
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">AUTONOMOUS DISCOVERY</p><h3>AI Opportunity Scout</h3></div><Badge>{scoutStatus?.enabled ? "AUTO · EVERY 6 HOURS" : "SCHEDULE DISABLED"}</Badge></div>
              <p className="muted tiny">Scout checks public repositories for open contributions with an advertised reward.</p>
              <div className="scout-stats">
                <div><small>Last scan</small><strong>{scoutStatus?.latestRun?.started_at ? date(scoutStatus.latestRun.started_at) : "Not run yet"}</strong></div>
                <div><small>Last result</small><strong>{scoutStatus?.latestRun ? `${label(scoutStatus.latestRun.status)} · ${Number(scoutStatus.latestRun.candidates_new || 0)} new` : "Waiting for first scan"}</strong></div>
                <div><small>Screening mode</small><strong>{label(scoutStatus?.latestRun?.mode || "Awaiting first run")}</strong></div>
              </div>
              <button className="primary full" onClick={runOpportunityScout} disabled={busy}>◎ Run opportunity scan now</button>
              <p className="muted tiny">Country profile: {scoutStatus?.countryCode || "IR"} · Eligibility stays UNKNOWN unless the listing explicitly confirms it.</p>
              <div className="panel-subhead"><strong>Connected opportunity sources</strong><small>{opportunitySources.filter((source)=>source.enabled && source.terms_review_status === "APPROVED").length} active / {opportunitySources.length} registered</small></div>
              <div className="list">{opportunitySources.map((source)=><div className="list-row" key={source.source_key}>
                <span><strong>{source.display_name}</strong><small>{source.source_key === "GITHUB_BOUNTIES" ? "Public contributions" : label(source.connector_key)} · {label(source.terms_review_status)}</small></span>
                <span className={source.enabled ? "positive" : "muted"}>{source.enabled ? "Active" : source.terms_review_status === "REJECTED" ? "Restricted" : source.terms_review_status === "APPROVED" ? "Disabled" : "Awaiting access"}</span>
              </div>)}</div>
              <details className="workflow-details">
                <summary>Manual opportunity intake (optional)</summary>
              <form className="stack" onSubmit={submitOpportunity}>
                <label>Project title<input required minLength={3} value={newOpportunity.title} onChange={(e)=>setNewOpportunity({...newOpportunity,title:e.target.value})} placeholder="Spring Boot REST API development"/></label>
                <label>Project brief<textarea required minLength={20} rows={6} value={newOpportunity.description} onChange={(e)=>setNewOpportunity({...newOpportunity,description:e.target.value})} placeholder="Paste the project description here. Do not include passwords or private data."/></label>
                <div className="form-grid">
                  <label>Source<input value={newOpportunity.sourceName} onChange={(e)=>setNewOpportunity({...newOpportunity,sourceName:e.target.value})}/></label>
                  <label>Category<select value={newOpportunity.category} onChange={(e)=>setNewOpportunity({...newOpportunity,category:e.target.value})}><option value="SOFTWARE_DEVELOPMENT">Software development</option><option value="API_INTEGRATION">API integration</option><option value="WORDPRESS">WordPress / WooCommerce</option><option value="AUTOMATION">Automation</option><option value="AI">AI services</option><option value="OTHER">Other</option></select></label>
                </div>
                <label>Source URL<input type="url" value={newOpportunity.sourceUrl} onChange={(e)=>setNewOpportunity({...newOpportunity,sourceUrl:e.target.value})} placeholder="https://…"/></label>
                <div className="form-grid three">
                  <label>Budget min<input type="number" min="0" step="0.01" value={newOpportunity.budgetMin} onChange={(e)=>setNewOpportunity({...newOpportunity,budgetMin:e.target.value})}/></label>
                  <label>Budget max<input type="number" min="0" step="0.01" value={newOpportunity.budgetMax} onChange={(e)=>setNewOpportunity({...newOpportunity,budgetMax:e.target.value})}/></label>
                  <label>Currency<select value={newOpportunity.currency} onChange={(e)=>setNewOpportunity({...newOpportunity,currency:e.target.value})}><option>USD</option><option>IRR</option><option>EUR</option><option>USDT</option><option>USDC</option></select></label>
                </div>
                <p className="muted tiny">Manual intake is optional. Automatically discovered listings are collected through the Scout above.</p>
                <button className="secondary" disabled={busy}>Save & analyze opportunity →</button>
              </form>
              </details>
            </section>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">OPPORTUNITY PIPELINE</p><h3>{visibleOpportunities.length} opportunities</h3></div></div>
              <label className="tiny muted"><input type="checkbox" checked={showJobListings} onChange={(event) => setShowJobListings(event.target.checked)}/> Include previous job listings</label>
              {visibleOpportunities.length === 0 ? <Empty text="The Scout has not found any matching leads yet. Run a scan or wait for the next scheduled check."/> :
                <div className="opportunity-list">{visibleOpportunities.map((o) => <article className="opportunity-card" key={o.id}>
                  <div className="card-title-row"><h4>{o.title}</h4><Badge>{label(o.status)}</Badge></div>
                  <p className="muted clamp">{o.description}</p>
                  <div className="tag-row"><span>{label(o.source_name)}</span><span>{label(o.category)}</span>{o.source_company && <span>{o.source_company}</span>}{o.source_location && <span>{o.source_location}</span>}{o.source_employment_type && <span>{o.source_employment_type}</span>}{o.source_salary && <span>{o.source_name === "GITHUB_BOUNTIES" ? "Advertised reward: " : ""}{o.source_salary}</span>}{o.budget_max && <span>Budget up to {money(o.budget_max,o.currency)}</span>}</div>
                  {o.source_name === "GITHUB_BOUNTIES" && o.status !== "REJECTED" ?
                    <p className="muted tiny">Rewards are unverified until the sponsor, eligibility and payout method are confirmed.</p> :
                    o.discovery_summary && <p className="muted tiny">{o.discovery_summary}</p>}
                  {o.source_country_eligibility && <div className="tag-row"><span>Country eligibility: {label(o.source_country_eligibility)}</span></div>}
                  {o.fit_score != null && <div className="scores"><span>Fit <b>{o.fit_score}/100</b></span><span>Risk <b>{o.risk_score}/100</b></span>{o.estimated_hours != null && <span>Time <b>{o.estimated_hours}h</b></span>}</div>}
                  {o.source_url && <p className="tiny"><a href={o.source_url} target="_blank" rel="noopener noreferrer">Open original listing ↗</a> · Source: {label(o.source_name)}</p>}
                  {o.proposal_draft && <details><summary>View proposal draft</summary><pre className="proposal-text">{o.proposal_draft}</pre></details>}
                  <details className="workflow-details">
                    <summary>Research · Verify · Test</summary>
                    <div className="workflow-box">
                      <div className="button-row">
                        <button className="secondary small" disabled={busy} onClick={()=>perform(async()=>{
                          const result = await api<AnyRecord>(`/opportunities/${o.id}/research/auto`,{method:"POST",body:"{}"});
                          setAutoResearchResults((current)=>({...current,[o.id]:result}));
                        },"Independent research finished. All collected evidence remains UNVERIFIED until you review it.")}>Run independent multi-source research</button>
                        <button className="secondary small" disabled={busy} onClick={()=>perform(async()=>{
                          const report = await api<AnyRecord>(`/opportunities/${o.id}/research`);
                          const saved = report.researchRuns?.[0];
                          if (!saved) throw new Error("No saved independent research run exists for this opportunity.");
                          const parsed = saved.findings_json_text ? JSON.parse(saved.findings_json_text) : {};
                          setAutoResearchResults((current)=>({...current,[o.id]:{...parsed,status:saved.status,researchRunId:saved.id,verificationStatus:"UNVERIFIED",ownerReviewRequired:true}}));
                        },"Latest saved research loaded.")}>Load saved research</button>
                      </div>
                      {autoResearchResults[o.id] && <div className="notice-box">
                        <strong>Independent research · {label(autoResearchResults[o.id].status)}</strong>
                        <p>{autoResearchResults[o.id].synthesis || autoResearchResults[o.id].providerAnswer || "Sources collected; configure an LLM provider for a synthesized report."}</p>
                        <small>{autoResearchResults[o.id].evidenceAdded ?? autoResearchResults[o.id].findings?.length ?? 0} research sources · Owner verification required</small>
                        <ul>{(autoResearchResults[o.id].findings || []).slice(0,5).map((finding:AnyRecord)=><li key={finding.url}><a href={finding.url} target="_blank" rel="noopener noreferrer">{finding.title || finding.url}</a></li>)}</ul>
                      </div>}

                      <p className="eyebrow">01 / RESEARCH REPORT</p>
                      <form className="stack compact-form" onSubmit={(event)=>{
                        event.preventDefault();
                        const form = new FormData(event.currentTarget);
                        const data = {
                          platformName: String(form.get("platformName") || ""),
                          officialTermsUrl: String(form.get("officialTermsUrl") || ""),
                          payoutEvidenceUrl: String(form.get("payoutEvidenceUrl") || ""),
                          paymentMethod: String(form.get("paymentMethod") || ""),
                          countryCode: String(form.get("countryCode") || ""),
                          countryEligible: form.get("countryEligible") === "on",
                          termsReviewed: form.get("termsReviewed") === "on",
                          automationPolicy: String(form.get("automationPolicy") || "MANUAL_ONLY"),
                          capitalRequired: Number(form.get("capitalRequired") || 0),
                          riskScore: Number(form.get("riskScore") || 50),
                          notes: String(form.get("notes") || ""),
                        };
                        perform(()=>api(`/opportunities/${o.id}/research`,{method:"POST",body:JSON.stringify(data)}),"Research report saved.");
                      }}>
                        <label>Platform / source name<input name="platformName" required defaultValue={o.source_name || "MANUAL"}/></label>
                        <label>Official terms URL<input name="officialTermsUrl" type="url" placeholder="https://official-terms…"/></label>
                        <label>Independent payout evidence URL<input name="payoutEvidenceUrl" type="url" placeholder="Official payout terms or independent evidence"/></label>
                        <div className="form-grid">
                          <label>Payment method<input name="paymentMethod" placeholder="Escrow / bank transfer / crypto"/></label>
                          <label>Eligible country code<input name="countryCode" placeholder="IR / US / GB"/></label>
                        </div>
                        <div className="form-grid three">
                          <label>Capital required<input name="capitalRequired" type="number" min="0" step="0.0001" defaultValue="0"/></label>
                          <label>Risk score (0–100)<input name="riskScore" type="number" min="0" max="100" defaultValue="30"/></label>
                          <label>Automation policy<select name="automationPolicy"><option value="MANUAL_ONLY">Manual only</option><option value="API_ALLOWED">Official API allowed</option><option value="BROWSER_ALLOWED">Browser allowed by terms</option><option value="PROHIBITED">Prohibited</option></select></label>
                        </div>
                        <label className="check-label"><input name="countryEligible" type="checkbox"/> Country eligibility checked and confirmed</label>
                        <label className="check-label"><input name="termsReviewed" type="checkbox"/> Official terms reviewed</label>
                        <label>Research notes<textarea name="notes" required minLength={10} rows={3} placeholder="Summarize payout rules, fees, restrictions and evidence."/></label>
                        <button className="secondary small" disabled={busy}>Save research report</button>
                      </form>
                    </div>
                    <div className="workflow-box">
                      <p className="eyebrow">02 / VERIFICATION</p>
                      <form className="stack compact-form" onSubmit={(event)=>{
                        event.preventDefault();
                        const form = new FormData(event.currentTarget);
                        const data = {
                          independentPaymentEvidence: form.get("independentPaymentEvidence") === "on",
                          eligibilityConfirmed: form.get("eligibilityConfirmed") === "on",
                          termsReviewed: form.get("verificationTermsReviewed") === "on",
                          capitalFree: form.get("capitalFree") === "on",
                          riskScore: Number(form.get("verificationRiskScore") || 50),
                          reason: String(form.get("verificationReason") || ""),
                        };
                        perform(()=>api(`/opportunities/${o.id}/verify`,{method:"POST",body:JSON.stringify(data)}),"Verification result recorded.");
                      }}>
                        <label className="check-label"><input name="independentPaymentEvidence" type="checkbox"/> Independent payout evidence inspected</label>
                        <label className="check-label"><input name="eligibilityConfirmed" type="checkbox"/> My country / account eligibility confirmed</label>
                        <label className="check-label"><input name="verificationTermsReviewed" type="checkbox"/> Official terms reviewed and understood</label>
                        <label className="check-label"><input name="capitalFree" type="checkbox"/> No upfront capital, deposit or investment required</label>
                        <label>Final risk score<input name="verificationRiskScore" type="number" min="0" max="100" defaultValue={o.risk_score ?? 30}/></label>
                        <label>Verification reasoning<textarea name="verificationReason" required minLength={10} rows={3} placeholder="Write the evidence and reasons for this decision."/></label>
                        <button className="secondary small" disabled={busy || o.status!=="RESEARCHED"}>Record verification</button>
                        <small className="muted">Verification succeeds only when all checks pass and risk score is 40 or lower.</small>
                      </form>
                    </div>
                    <div className="workflow-box">
                      <p className="eyebrow">03 / CONTROLLED TEST</p>
                      <form className="stack compact-form" onSubmit={(event)=>{
                        event.preventDefault();
                        const form = new FormData(event.currentTarget);
                        const data = {
                          testType: String(form.get("testType") || "SCOPE_REVIEW"),
                          passed: form.get("testPassed") === "on",
                          notes: String(form.get("testNotes") || ""),
                          actualCost: Number(form.get("actualCost") || 0),
                          actualHours: Number(form.get("actualHours") || 0),
                        };
                        perform(()=>api(`/opportunities/${o.id}/test`,{method:"POST",body:JSON.stringify(data)}),"Test result recorded.");
                      }}>
                        <label>Test type<select name="testType"><option value="SCOPE_REVIEW">Scope review</option><option value="SANDBOX_POC">Sandbox proof of concept</option><option value="DRY_RUN">Dry run</option><option value="PAYMENT_FLOW_REVIEW">Payment flow review</option></select></label>
                        <div className="form-grid"><label>Actual cost<input name="actualCost" type="number" min="0" step="0.0001" defaultValue="0"/></label><label>Actual hours<input name="actualHours" type="number" min="0" step="0.25" defaultValue="0"/></label></div>
                        <label className="check-label"><input name="testPassed" type="checkbox"/> Test passed</label>
                        <label>Test notes<textarea name="testNotes" required minLength={10} rows={3} placeholder="What was tested and what evidence supports the result?"/></label>
                        <button className="secondary small" disabled={busy || o.status!=="VERIFIED"}>Record test result</button>
                        <small className="muted">A test record is not an external paid execution. Real client work starts only after owner acceptance.</small>
                      </form>
                    </div>
                  </details>
                  <div className="button-row">
                    <button className="secondary small" disabled={busy} onClick={()=>perform(()=>api(`/opportunities/${o.id}/analyze`,{method:"POST",body:"{}"}),"Analysis queued")}>Analyze</button>
                    <button className="secondary small" disabled={busy || !o.analysis_json} onClick={()=>perform(()=>api(`/opportunities/${o.id}/proposal`,{method:"POST",body:"{}"}),"Proposal draft queued")}>Draft proposal</button>
                    <button className="secondary small" disabled={busy || o.status!=="TESTED"} onClick={()=>perform(()=>api(`/opportunities/${o.id}/approval`,{method:"POST",body:JSON.stringify({reason:"Owner review of research, verification, test evidence and proposal"})}),"Approval requested")}>Request approval</button>
                  </div>
                  <small className="muted">Added {date(o.created_at)}</small>
                </article>)}</div>}
            </section>
          </div>
        )}

        {tab === "approvals" && (
          <section className="panel">
            <div className="panel-head"><div><p className="eyebrow">HUMAN IN THE LOOP</p><h3>Pending approvals</h3></div><Badge>{approvals.length} pending</Badge></div>
            {approvals.length === 0 ? <Empty text="No approvals are waiting for you."/> : <div className="table-wrap"><table><thead><tr><th>Resource</th><th>Action</th><th>Reason</th><th>Requested</th><th>Decision</th></tr></thead><tbody>
              {approvals.map((a)=><tr key={a.id}><td>{a.resource_type}<small>{String(a.resource_id).slice(0,8)}…</small></td><td>{label(a.action)}</td><td>{a.reason}</td><td>{date(a.requested_at)}</td><td><div className="button-row"><button className="primary small" onClick={()=>perform(()=>api(`/approvals/${a.id}/decision`,{method:"POST",body:JSON.stringify({approved:true,note:"Approved by owner"})}),"Approved")}>Approve</button><button className="danger small" onClick={()=>perform(()=>api(`/approvals/${a.id}/decision`,{method:"POST",body:JSON.stringify({approved:false,note:"Rejected by owner"})}),"Rejected")}>Reject</button></div></td></tr>)}
            </tbody></table></div>}
          </section>
        )}

        {tab === "projects" && (
          <div className="content-grid">
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">CLIENT DELIVERY</p><h3>Create project</h3></div></div>
              <form className="stack" onSubmit={createProject}>
                <label>Client name<input required value={newProject.clientName} onChange={(e)=>setNewProject({...newProject,clientName:e.target.value})}/></label>
                <label>Project title<input required value={newProject.title} onChange={(e)=>setNewProject({...newProject,title:e.target.value})}/></label>
                <label>Description<textarea rows={4} value={newProject.description} onChange={(e)=>setNewProject({...newProject,description:e.target.value})}/></label>
                <div className="form-grid"><label>Contract amount<input type="number" min="0" step="0.01" value={newProject.contractAmount} onChange={(e)=>setNewProject({...newProject,contractAmount:e.target.value})}/></label><label>Currency<select value={newProject.currency} onChange={(e)=>setNewProject({...newProject,currency:e.target.value})}><option>USD</option><option>IRR</option><option>EUR</option></select></label></div>
                <label>Due date<input type="date" value={newProject.dueDate} onChange={(e)=>setNewProject({...newProject,dueDate:e.target.value})}/></label>
                <button className="primary" disabled={busy}>Create project</button>
              </form>
            </section>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">DELIVERY MANAGEMENT</p><h3>{projects.length} projects</h3></div></div>
              {projects.length === 0 ? <Empty text="No client projects yet."/> : <div className="project-list">{projects.map((p)=><article className="project-card" key={p.id}>
                <div className="card-title-row"><h4>{p.title}</h4><Badge>{label(p.status)}</Badge></div><p className="muted">{p.client_name} · {money(p.contract_amount,p.currency)}</p>
                {p.tasks?.map((t:AnyRecord)=><div className="task-inline" key={t.id}><span>{t.title}</span><select value={t.status} onChange={(e)=>perform(()=>api(`/projects/${p.id}/tasks/${t.id}`,{method:"PATCH",body:JSON.stringify({status:e.target.value})}),"Task updated")}><option value="TODO">To do</option><option value="IN_PROGRESS">In progress</option><option value="REVIEW">Review</option><option value="DONE">Done</option><option value="BLOCKED">Blocked</option></select></div>)}
                <form className="inline-form" onSubmit={(e)=>{e.preventDefault();const title=workItemDraft[p.id]||""; if(!title.trim())return; perform(async()=>{await api(`/projects/${p.id}/tasks`,{method:"POST",body:JSON.stringify({title,priority:"NORMAL"})});setWorkItemDraft({...workItemDraft,[p.id]:""});},"Work item added");}}>
                  <input aria-label="New work item" placeholder="Add a delivery task…" value={workItemDraft[p.id]||""} onChange={(e)=>setWorkItemDraft({...workItemDraft,[p.id]:e.target.value})}/><button className="secondary small">＋</button>
                </form>
              </article>)}</div>}
            </section>
          </div>
        )}

        {tab === "finance" && (
          <>
            <div className="content-grid">
              <section className="panel"><div className="panel-head"><div><p className="eyebrow">INCOME LEDGER</p><h3>Record income</h3></div></div>
                <form className="stack" onSubmit={submitIncome}>
                  <label>Source<input required value={newIncome.sourceName} onChange={(e)=>setNewIncome({...newIncome,sourceName:e.target.value})}/></label>
                  <label>Description<input value={newIncome.description} onChange={(e)=>setNewIncome({...newIncome,description:e.target.value})}/></label>
                  <div className="form-grid"><label>Amount<input required type="number" min="0" step="0.00000001" value={newIncome.amount} onChange={(e)=>setNewIncome({...newIncome,amount:e.target.value})}/></label><label>Currency<select value={newIncome.currency} onChange={(e)=>setNewIncome({...newIncome,currency:e.target.value})}><option>USD</option><option>IRR</option><option>EUR</option><option>USDT</option><option>USDC</option><option>ETH</option></select></label></div>
                  <label>Income status<select value={newIncome.status} onChange={(e)=>setNewIncome({...newIncome,status:e.target.value})}><option value="ESTIMATED">Estimated</option><option value="EARNED_UNCONFIRMED">Earned · unconfirmed</option><option value="CONFIRMED">Confirmed</option><option value="WITHDRAWAL_REQUESTED">Withdrawal requested</option><option value="PAID_OUT">Paid out</option><option value="RECEIVED">Received (realized)</option></select></label>
                  <button className="primary" disabled={busy}>Save income</button>
                </form>
              </section>
              <section className="panel"><div className="panel-head"><div><p className="eyebrow">OPERATING COSTS</p><h3>Record expense</h3></div></div>
                <form className="stack" onSubmit={submitExpense}>
                  <label>Category<input required value={newExpense.category} onChange={(e)=>setNewExpense({...newExpense,category:e.target.value})}/></label>
                  <label>Description<input value={newExpense.description} onChange={(e)=>setNewExpense({...newExpense,description:e.target.value})}/></label>
                  <div className="form-grid"><label>Amount<input required type="number" min="0" step="0.00000001" value={newExpense.amount} onChange={(e)=>setNewExpense({...newExpense,amount:e.target.value})}/></label><label>Currency<select value={newExpense.currency} onChange={(e)=>setNewExpense({...newExpense,currency:e.target.value})}><option>USD</option><option>IRR</option><option>EUR</option><option>USDT</option><option>USDC</option><option>ETH</option></select></label></div>
                  <button className="secondary" disabled={busy}>Save expense</button>
                </form>
              </section>
            </div>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">FINANCIAL LEDGER</p><h3>Recorded income & expenses</h3></div></div>
              <div className="table-wrap"><table><thead><tr><th>Type</th><th>Source / Category</th><th>Amount</th><th>Status / Date</th></tr></thead><tbody>
                {income.map((r)=><tr key={r.id}><td><Badge>Income</Badge></td><td>{r.source_name}<small>{r.description}</small></td><td className="positive">{money(r.amount,r.currency)}</td><td>{label(r.status)}<small>{date(r.received_at||r.created_at)}</small></td></tr>)}
                {expenses.map((r)=><tr key={r.id}><td><Badge>Expense</Badge></td><td>{r.category}<small>{r.description}</small></td><td className="negative">−{money(r.amount,r.currency)}</td><td>{date(r.expense_date)}</td></tr>)}
                {income.length+expenses.length===0 && <tr><td colSpan={4}>No financial entries yet.</td></tr>}
              </tbody></table></div>
              <p className="muted tiny">AIC never combines different currencies into one total. Only RECEIVED income counts as realized income.</p>
            </section>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">PAYMENT TRACKING</p><h3>Expected & received payments</h3></div><Badge>{paymentRecords.length} records</Badge></div>
              <form className="form-grid" onSubmit={createPaymentExpectation}>
                <label>Related project<select required value={newPayment.projectId} onChange={(e)=>setNewPayment({...newPayment,projectId:e.target.value})}><option value="">Select project</option>{projects.map((project)=><option key={project.id} value={project.id}>{project.title}</option>)}</select></label>
                <label>Provider<input required maxLength={120} value={newPayment.provider} onChange={(e)=>setNewPayment({...newPayment,provider:e.target.value})}/></label>
                <label>Expected amount<input required type="number" min="0.000000000000000001" step="0.000000000000000001" value={newPayment.amount} onChange={(e)=>setNewPayment({...newPayment,amount:e.target.value})}/></label>
                <label>Currency<input required minLength={3} maxLength={8} value={newPayment.currency} onChange={(e)=>setNewPayment({...newPayment,currency:e.target.value.toUpperCase()})}/></label>
                <button className="primary" disabled={busy || projects.length===0}>Record expected payment</button>
              </form>
              {paymentRecords.length===0 ? <Empty text="No payment records yet. Incoming MetaMask transfers can be recognized from the Treasury tab."/> :
                <div className="table-wrap"><table><thead><tr><th>Provider</th><th>Reference</th><th>Amount</th><th>Status / Action</th></tr></thead><tbody>{paymentRecords.map((payment)=><tr key={payment.id}><td>{payment.provider}</td><td><small>{payment.provider_reference || payment.id}</small></td><td>{money(payment.amount,payment.currency)}</td><td><Badge>{label(payment.status)}</Badge>{["PENDING","CONFIRMED"].includes(payment.status) && <button className="secondary small" onClick={()=>{setSelectedPaymentId(payment.id);setPaymentReceipt({providerReference:"",evidenceUrl:"",evidenceNote:""});}}>Record receipt</button>}</td></tr>)}</tbody></table></div>}
              {selectedPaymentId && <form className="stack receipt-form" onSubmit={recordPaymentReceipt}>
                <strong>Receipt evidence</strong>
                <label>Provider transaction/reference<input required maxLength={240} value={paymentReceipt.providerReference} onChange={(e)=>setPaymentReceipt({...paymentReceipt,providerReference:e.target.value})}/></label>
                <label>HTTPS evidence URL<input required type="url" value={paymentReceipt.evidenceUrl} onChange={(e)=>setPaymentReceipt({...paymentReceipt,evidenceUrl:e.target.value})} placeholder="https://…"/></label>
                <label>Verification note<textarea required minLength={10} maxLength={2000} rows={2} value={paymentReceipt.evidenceNote} onChange={(e)=>setPaymentReceipt({...paymentReceipt,evidenceNote:e.target.value})}/></label>
                <div className="button-row"><button className="primary small" disabled={busy}>Confirm receipt</button><button type="button" className="secondary small" onClick={()=>setSelectedPaymentId("")}>Cancel</button></div>
              </form>}
            </section>
          </>
        )}

        {tab === "execution" && (
          <>
            <div className="content-grid">
              <section className="panel"><div className="panel-head"><div><p className="eyebrow">OWNER-APPROVED EXECUTION</p><h3>Native wallet transfer</h3></div><Badge>{wallet?.ownershipVerified ? (wallet?.walletTransferEnabled ? "MetaMask verified · transfer enabled" : "MetaMask verified · transfer disabled") : "Wallet required"}</Badge></div>
                <p className="muted tiny">AIC prepares and records the plan. You approve it here, then MetaMask shows the actual transaction for a separate final confirmation. Only native EVM coin transfers are supported in this first live adapter.</p>
                <form className="stack" onSubmit={createWalletTransferPlan}>
                  <label>Related project<select required value={newTransfer.projectId} onChange={(e)=>setNewTransfer({...newTransfer,projectId:e.target.value})}><option value="">Select a project</option>{projects.map((project)=><option key={project.id} value={project.id}>{project.title}</option>)}</select></label>
                  <label>Recipient public address<input required pattern="0x[a-fA-F0-9]{40}" value={newTransfer.toAddress} onChange={(e)=>setNewTransfer({...newTransfer,toAddress:e.target.value})} placeholder="0x…"/></label>
                  <label>Amount ({wallet?.wallet?.native_symbol || "ETH"})<input required type="number" min="0.000000000000000001" step="0.000000000000000001" value={newTransfer.amount} onChange={(e)=>setNewTransfer({...newTransfer,amount:e.target.value})}/></label>
                  <div className="notice-box">Network: {wallet?.wallet?.network_name || "Connect MetaMask first"} · Chain ID: {wallet?.wallet?.chain_id || "—"}. Outgoing transfers: {wallet?.walletTransferEnabled ? "enabled by operator" : "disabled by default"}.</div>
                  <button className="primary" disabled={busy || !wallet?.ownershipVerified || projects.length===0}>Create transfer plan</button>
                </form>
              </section>
              <section className="panel"><div className="panel-head"><div><p className="eyebrow">EXECUTION POLICY</p><h3>Two confirmations</h3></div></div>
                <div className="list"><div className="list-row"><span>1. AIC owner approval</span><Badge>Required</Badge></div><div className="list-row"><span>2. MetaMask transaction approval</span><Badge>Required</Badge></div><div className="list-row"><span>3. RPC transaction verification</span><Badge>Required</Badge></div><div className="list-row"><span>4. On-chain receipt confirmation</span><Badge>Required</Badge></div></div>
                <div className="notice-box danger-box">A blockchain transfer is irreversible. Verify the recipient, network, amount and gas fee inside MetaMask before confirming. AIC never receives your private key.</div>
              </section>
            </div>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">DURABLE EXECUTION PLANS</p><h3>{executionPlans.length} plans</h3></div><button className="secondary small" onClick={()=>perform(refresh,"Execution plans refreshed")}>Refresh</button></div>
              {executionPlans.length===0 ? <Empty text="No execution plans yet."/> : <div className="project-list">{executionPlans.map((plan)=><article className="project-card" key={plan.id}>
                <div className="card-title-row"><h4>{label(plan.action_type)}</h4><Badge>{label(plan.status)}</Badge></div>
                <small className="muted">{plan.adapter_key} · {date(plan.created_at)}</small>
                {plan.tx_hash && <p className="tiny"><code>{plan.tx_hash}</code></p>}
                <div className="button-row">
                  {plan.status === "PLANNED" && <button className="primary small" disabled={busy} onClick={()=>approveExecutionPlan(plan)}>Approve plan</button>}
                  {plan.status === "APPROVED" && plan.action_type === "WALLET_NATIVE_TRANSFER" && <button className="primary small" disabled={busy || !wallet?.walletTransferEnabled} onClick={()=>sendExecutionPlan(plan)}>Send via MetaMask</button>}
                  {plan.status === "SUBMITTED" && <button className="secondary small" disabled={busy} onClick={()=>confirmExecutionPlan(plan)}>Check on-chain receipt</button>}
                  {plan.status === "APPROVED" && plan.dry_run && <button className="secondary small" disabled={busy} onClick={()=>perform(()=>api(`/execution-plans/${plan.id}/run`,{method:"POST",body:"{}"}),"Dry run completed without external side effects")}>Run dry run</button>}
                </div>
              </article>)}</div>}
            </section>
          </>
        )}

        {tab === "agents" && <section className="panel">
          <div className="panel-head"><div><p className="eyebrow">{"CONTROLLED AI WORKFORCE"}</p><h3>{"Agent registry"}</h3></div>
            <Badge>{Object.values(agentRegistry).filter((entry) => entry.enabled && entry.workflowAvailable).length} {"Workflows ready"}</Badge>
          </div>
          <div className="agent-grid">{agents.map((agent) => {
            const entry = agentRegistry[agent.agent_key];
            const activity = agentActivity[agent.agent_key];
            const scan = agent.agent_key === "OPPORTUNITY_SCOUT_AGENT" ? scoutStatus?.latestRun : null;
            const result = activity ? agentResults[activity.task_id] : null;
            const status = !agent.enabled ? "Disabled" : activity ? label(activity.status) :
              scan ? label(scan.status) : entry?.workflowAvailable ? "Workflow ready" : "Registered only";
            return <article className="agent-card" key={agent.agent_key}>
              <div><h4>{agent.name}</h4><small>{label(agent.department)}</small></div>
              <Badge>{status}</Badge>
              <p className="muted">{agent.role_description}</p>
              {activity ? <small>{label(activity.task_type)} · {date(activity.finished_at || activity.started_at || activity.created_at)}</small>
                : scan ? <small>{date(scan.completed_at || scan.started_at)} · {scan.candidates_new ?? 0} {"opportunities"}</small>
                : <small className="muted">{"No recorded activity"}</small>}
              {activity?.error_message && <small className="muted">{activity.error_message}</small>}
              {activity?.status === "SUCCEEDED" && !result && <button className="secondary small" onClick={() => loadAgentResult(activity.task_id)}>{"Latest task result"}</button>}
              {result && <details open><summary>{"Latest task result"}</summary><pre className="proposal-text">{JSON.stringify(result, null, 2)}</pre></details>}
            </article>;
          })}</div>
        </section>}


        {tab === "missions" && (
          <div className="content-grid">
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">CEO PLANNER</p><h3>Create a company mission</h3></div><Badge>Plan only</Badge></div>
              <form className="stack" onSubmit={submitMission}>
                <label>Mission title<input required minLength={3} value={newMission.title} onChange={(e)=>setNewMission({...newMission,title:e.target.value})} placeholder="Find and qualify software development opportunities"/></label>
                <label>Mission brief<textarea required minLength={10} rows={6} value={newMission.description} onChange={(e)=>setNewMission({...newMission,description:e.target.value})} placeholder="Describe the goal, constraints and expected outcome."/></label>
                <button className="primary" disabled={busy}>Send to CEO Planner →</button>
              </form>
              <div className="notice-box">The CEO Planner currently creates a structured plan in Demo mode. It cannot grant permissions, increase budgets or start external income activity.</div>
            </section>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">MISSION HISTORY</p><h3>{missions.length} missions</h3></div></div>
              {missions.length===0 ? <Empty text="No missions have been created yet."/> : <div className="project-list">{missions.map((m)=><article className="project-card" key={m.id}>
                <div className="card-title-row"><h4>{m.title}</h4><Badge>{label(m.status)}</Badge></div>
                <p className="muted">{m.description}</p>
                <div className="tag-row"><span>{label(m.mission_type)}</span><span>{date(m.created_at)}</span></div>
                <small className="muted">Mission ID: {String(m.id).slice(0,12)}…</small>
              </article>)}</div>}
            </section>
          </div>
        )}

        {tab === "optimization" && (
          <>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">CONTINUOUS LEARNING</p><h3>Agent performance</h3></div>
                <button className="primary small" disabled={busy} onClick={()=>perform(()=>api("/agents/learning/review",{method:"POST",body:"{}"}),"Learning review completed. Eligible strategy profiles were automatically updated; recommendations remain available for review.")}>Run learning review</button>
              </div>
              {agentPerformance.length===0 ? <Empty text="No agent performance records yet."/> : <div className="table-wrap"><table><thead><tr><th>Agent</th><th>Total tasks</th><th>Successful</th><th>Failed</th><th>Pending</th></tr></thead><tbody>
                {agentPerformance.map((a)=><tr key={a.agent_key}><td>{a.name}<small>{a.agent_key} · {label(a.department)}</small></td><td>{a.total_tasks}</td><td className="positive">{a.succeeded_tasks}</td><td className="negative">{a.failed_tasks}</td><td>{a.pending_tasks}</td></tr>)}
              </tbody></table></div>}
            </section>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">OWNER-CONTROLLED CHANGES</p><h3>Optimization recommendations</h3></div><Badge>{recommendations.length} proposed</Badge></div>
              {recommendations.length===0 ? <Empty text="No pending recommendations. Run a review after agents have task history."/> : <div className="project-list">{recommendations.map((r)=><article className="project-card" key={r.id}>
                <div className="card-title-row"><h4>{r.title}</h4><Badge>{label(r.recommendation_type)}</Badge></div>
                <p className="muted">{r.rationale}</p>
                <small className="muted">Agent: {r.agent_key || "Company-wide"} · Created {date(r.created_at)}</small>
                <div className="button-row">
                  <button className="primary small" disabled={busy} onClick={()=>perform(()=>api(`/agents/optimization-recommendations/${r.id}/decision`,{method:"POST",body:JSON.stringify({accepted:true,note:"Accepted by owner; implementation requires a separate reviewed change."})}),"Recommendation accepted for follow-up.")}>Accept recommendation</button>
                  <button className="danger small" disabled={busy} onClick={()=>perform(()=>api(`/agents/optimization-recommendations/${r.id}/decision`,{method:"POST",body:JSON.stringify({accepted:false,note:"Rejected by owner"})}),"Recommendation rejected.")}>Reject</button>
                </div>
              </article>)}</div>}
              <div className="notice-box">AIC now automatically tunes only bounded strategy-scoring weights after at least five evaluated outcomes in 30 days. Changes are versioned and reversible. It never changes prompts, permissions, tool access, budgets, model access or execution status.</div>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">AUTOMATIC BEHAVIOR PROFILES</p><h3>{behaviorProfiles.length} active profiles</h3></div></div>
              {behaviorProfiles.length===0 ? <Empty text="Profiles are created after an agent has at least five recent evaluated outcomes."/> : <div className="table-wrap"><table><thead><tr><th>Agent</th><th>Version</th><th>Evidence</th><th>Average quality</th><th>Updated</th></tr></thead><tbody>{behaviorProfiles.map((profile)=><tr key={profile.agent_key}><td>{profile.agent_name}</td><td>v{profile.profile_version}</td><td>{profile.evidence_count}</td><td>{profile.average_quality ?? "—"}</td><td>{date(profile.updated_at)}</td></tr>)}</tbody></table></div>}
            </section>
            </section>
          </>
        )}

        {tab === "engineering" && (
          <div className="content-grid">
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">ENGINEERING DEPARTMENT</p><h3>Register an issue</h3></div></div>
              <form className="stack" onSubmit={submitEngineeringIssue}>
                <label>Issue title<input required value={newEngineeringIssue.title} onChange={(e)=>setNewEngineeringIssue({...newEngineeringIssue,title:e.target.value})}/></label>
                <label>Description<textarea required minLength={10} rows={6} value={newEngineeringIssue.description} onChange={(e)=>setNewEngineeringIssue({...newEngineeringIssue,description:e.target.value})}/></label>
                <div className="form-grid">
                  <label>Severity<select value={newEngineeringIssue.severity} onChange={(e)=>setNewEngineeringIssue({...newEngineeringIssue,severity:e.target.value})}><option>LOW</option><option>MEDIUM</option><option>HIGH</option><option>CRITICAL</option></select></label>
                  <label>Category<select value={newEngineeringIssue.category} onChange={(e)=>setNewEngineeringIssue({...newEngineeringIssue,category:e.target.value})}><option>BUG</option><option>SECURITY</option><option>PERFORMANCE</option><option>TECH_DEBT</option><option>FEATURE</option></select></label>
                </div>
                <label>Repository (optional)<input value={newEngineeringIssue.repository} onChange={(e)=>setNewEngineeringIssue({...newEngineeringIssue,repository:e.target.value})} placeholder="owner/repository"/></label>
                <label>File path (optional)<input value={newEngineeringIssue.filePath} onChange={(e)=>setNewEngineeringIssue({...newEngineeringIssue,filePath:e.target.value})} placeholder="apps/aic-core/src/…"/></label>
                <button className="primary" disabled={busy}>Record engineering issue</button>
              </form>
            </section>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">ISSUE REGISTER</p><h3>{engineeringIssues.length} issues</h3></div></div>
              {engineeringIssues.length===0 ? <Empty text="No engineering issues recorded."/> : <div className="project-list">{engineeringIssues.map((issue)=><article className="project-card" key={issue.id}>
                <div className="card-title-row"><h4>{issue.title}</h4><Badge>{label(issue.severity)}</Badge></div>
                <p className="muted">{issue.description}</p>
                <div className="tag-row"><span>{label(issue.category)}</span><span>{label(issue.status)}</span>{issue.file_path && <span>{issue.file_path}</span>}</div>
                <button className="secondary small" disabled={busy} onClick={()=>perform(()=>api(`/engineering/issues/${issue.id}/plan`,{method:"POST",body:"{}"}),"A change and test plan has been drafted; no source code was modified.")}>Draft fix & test plan</button>
              </article>)}</div>}
              <div className="notice-box">Engineering currently records issues and drafts plans. GitHub branch creation, code writing, push and PR automation require a real Git repository, GitHub App credentials and isolated sandbox review.</div>
            </section>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">GIT AUDIT</p><h3>Git operations</h3></div></div>
              {gitOperations.length===0 ? <Empty text="No Git operations have been performed. No commits or pushes were made."/> :
                <div className="table-wrap"><table><thead><tr><th>Operation</th><th>Repository</th><th>Branch</th><th>Status</th></tr></thead><tbody>{gitOperations.map((g)=><tr key={g.id}><td>{label(g.operation)}</td><td>{g.repository}</td><td>{g.branch_name || "—"}</td><td><Badge>{label(g.status)}</Badge></td></tr>)}</tbody></table></div>}
            </section>
          </div>
        )}

        {tab === "tasks" && <section className="panel"><div className="panel-head"><div><p className="eyebrow">MISSION ORCHESTRATION</p><h3>Agent tasks</h3></div><button className="secondary small" onClick={()=>perform(refresh)}>Refresh tasks</button></div>
          {tasks.length===0?<Empty text="No agent tasks yet. Add an opportunity and request analysis."/>:<div className="table-wrap"><table><thead><tr><th>Task</th><th>Agent</th><th>Status</th><th>Attempts</th><th>Created</th></tr></thead><tbody>{tasks.map((t)=><tr key={t.id}><td>{label(t.task_type)}<small>{String(t.id).slice(0,12)}…</small>{t.error_message&&<small className="negative">{t.error_message}</small>}</td><td>{t.agent_key}</td><td><Badge>{label(t.status)}</Badge></td><td>{t.attempt_count}/{t.max_attempts}</td><td>{date(t.created_at)}</td></tr>)}</tbody></table></div>}
        </section>}

        {tab === "wallet" && (
          <div className="content-grid">
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">METAMASK TREASURY</p><h3>Connect your wallet</h3></div><Badge>{wallet?.ownershipVerified ? "Verified" : "Not connected"}</Badge></div>
              <p className="muted tiny">Connect MetaMask and sign a one-time ownership challenge. The signature is not a transaction and grants AIC no spending permission.</p>
              <button className="primary full" disabled={busy} onClick={connectMetaMask}>◇ {wallet?.ownershipVerified ? "Reconnect MetaMask" : "Connect MetaMask"}</button>
              {wallet?.configured && <div className="wallet-address">{wallet.wallet?.wallet_address}</div>}
              <div className="notice-box">Never enter or share a Seed Phrase or Private Key. AIC does not receive wallet keys or custody your funds. Every transfer must be reviewed in MetaMask itself.</div>
            </section>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">WALLET STATUS</p><h3>Current treasury</h3></div><button className="secondary small" onClick={()=>perform(()=>api("/wallet/refresh",{method:"POST",body:"{}"}),"Wallet scan completed")}>↻ Refresh chain</button></div>
              {wallet?.configured ? <><div className="wallet-address">{wallet.wallet?.wallet_address}</div><div className="metric-grid compact"><Metric title="Network" value={wallet.wallet?.network_name}/><Metric title="Balance" value={wallet.wallet?.last_balance ?? "—"} note={wallet.wallet?.native_symbol}/><Metric title="Last scanned block" value={wallet.wallet?.last_scanned_block ?? "—"}/></div><small className="muted">Last check: {date(wallet.wallet?.last_checked_at)}</small></> : <Empty text="No public wallet address configured."/>}
              <div className="table-wrap"><table><thead><tr><th>Incoming transaction</th><th>Asset / amount</th><th>Block</th><th>Ledger</th></tr></thead><tbody>{transactions.map((t)=><tr key={t.id}><td><code>{String(t.tx_hash).slice(0,16)}…</code><small>{t.from_address}</small></td><td>{t.amount} {t.asset_symbol}</td><td>{t.block_number}</td><td>{t.status === "DETECTED" ? <button className="secondary small" disabled={busy} onClick={()=>perform(()=>api(`/wallet/transactions/${t.id}/recognize-income`,{method:"POST",body:"{}"}),"Incoming transfer recognized as realized income.")}>Record income</button> : <Badge>{label(t.status)}</Badge>}</td></tr>)}{transactions.length===0&&<tr><td colSpan={4}>No incoming transfers indexed.</td></tr>}</tbody></table></div>
              <p className="muted tiny">Native incoming transfers are indexed. ERC-20 token indexing is enabled only for contract addresses explicitly allowlisted by the operator. Wallet ownership: {wallet?.ownershipVerified ? "cryptographically verified" : "not verified"}.</p>
            </section>
          </div>
        )}

        {tab === "email" && <section className="panel"><div className="panel-head"><div><p className="eyebrow">EMAIL ONLY</p><h3>Notification outbox</h3></div><button className="secondary small" onClick={()=>perform(()=>api("/notifications/test-email",{method:"POST",body:"{}"}),"Test email queued")}>Send test email</button></div>
          {emails.length===0?<Empty text="No email notifications yet. Configure SMTP and OWNER_NOTIFICATION_EMAIL in .env to deliver messages."/>:<div className="table-wrap"><table><thead><tr><th>Subject</th><th>Recipient</th><th>Status</th><th>Created</th></tr></thead><tbody>{emails.map((e)=><tr key={e.id}><td>{e.subject}<small>{e.last_error}</small></td><td>{e.recipient}</td><td><Badge>{label(e.status)}</Badge></td><td>{date(e.created_at)}</td></tr>)}</tbody></table></div>}
          <div className="notice-box">Telegram is not part of AIC. If mail credentials are missing, notifications are kept in WAITING_CONFIG and no success is claimed.</div>
        </section>}

        {tab === "settings" && <section className="panel"><div className="panel-head"><div><p className="eyebrow">RUNTIME CONFIGURATION</p><h3>Safety & environment</h3></div><Badge>Read only</Badge></div>
          <div className="settings-grid"><Info title="Environment" value={systemStatus?.environment || "unknown"}/><Info title="Demo mode" value={String(systemStatus?.demoMode)}/><Info title="External execution" value={String(systemStatus?.executionEnabled)}/><Info title="Authenticated owner" value={me?.email || "—"}/></div>
          <div className="notice-box danger-box"><strong>Do not enable execution yet.</strong><p>Real marketplace connectors, policy gates, sandbox execution, complete audit/approval coverage, MFA and production hardening are not all complete. Keep AIC_DEMO_MODE=true, AIC_EXECUTION_ENABLED=false and AIC_WALLET_TRANSFER_ENABLED=false until a Sepolia testnet drill is completed.</p></div>
          <button className="danger" onClick={logout}>Sign out from this device</button>
        </section>}

        <footer className="app-footer"><span>AIC · Secure by design. Measured by reality.</span><span>Core API · {systemStatus?.environment || "LOCAL"} · {date(overview?.lastUpdated)}</span></footer>
      </section>
    </main>
  );
}

function Metric({ title, value, note }: { title: string; value: React.ReactNode; note?: string }) {
  return <article className="metric"><span>{title}</span><strong>{value}</strong>{note && <small>{note}</small>}</article>;
}
function Info({ title, value }: { title: string; value: string }) {
  return <div className="info-box"><small>{title}</small><strong>{value}</strong></div>;
}
function Empty({ text }: { text: string }) {
  return <div className="empty-state"><span>◇</span><p>{text}</p></div>;
}
