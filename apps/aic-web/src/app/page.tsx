"use client";

import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";

type AnyRecord = Record<string, any>;
type Tab = "overview" | "opportunities" | "approvals" | "projects" | "finance" | "agents" | "missions" | "tasks" | "optimization" | "engineering" | "wallet" | "email" | "settings";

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
  const [approvals, setApprovals] = useState<AnyRecord[]>([]);
  const [projects, setProjects] = useState<AnyRecord[]>([]);
  const [agents, setAgents] = useState<AnyRecord[]>([]);
  const [tasks, setTasks] = useState<AnyRecord[]>([]);
  const [income, setIncome] = useState<AnyRecord[]>([]);
  const [expenses, setExpenses] = useState<AnyRecord[]>([]);
  const [finance, setFinance] = useState<AnyRecord | null>(null);
  const [wallet, setWallet] = useState<AnyRecord | null>(null);
  const [transactions, setTransactions] = useState<AnyRecord[]>([]);
  const [emails, setEmails] = useState<AnyRecord[]>([]);
  const [systemStatus, setSystemStatus] = useState<AnyRecord | null>(null);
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
  }, []);

  useEffect(() => {
    let active = true;
    Promise.all([
      api<AnyRecord>("/auth/status"),
      api<AnyRecord>("/auth/me").catch(() => null),
    ])
      .then(async ([status, user]) => {
        if (!active) return;
        const needsSetup = Boolean(status?.setupRequired);
        setSetupRequired(needsSetup);
        setAuthMode(needsSetup ? "setup" : "login");
        if (user) {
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

  const submitWallet = async (event: FormEvent) => {
    event.preventDefault();
    await perform(async () => {
      await api("/wallet", { method: "PUT", body: JSON.stringify({ ...newWallet, chainId: Number(newWallet.chainId) }) });
    }, "Watch-only wallet configured. No signing key was requested or stored.");
  };

  const nav: { key: Tab; title: string; icon: string }[] = [
    { key: "overview", title: "Overview", icon: "⌂" },
    { key: "opportunities", title: "Opportunities", icon: "◎" },
    { key: "approvals", title: "Approvals", icon: "◇" },
    { key: "projects", title: "Projects", icon: "▣" },
    { key: "finance", title: "Finance", icon: "＄" },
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
            <strong>Authenticator enrollment — save this secret now</strong>
            <code>{setupMfa.secret}</code>
            <p>Add it to Google Authenticator, Aegis, 1Password or another TOTP app as a time-based code. The secret is displayed only during this setup session.</p>
            <small>OTP URI: {setupMfa.uri}</small>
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
          <div className="auth-foot">Demo mode · Real execution disabled · Private owner workspace</div>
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
          <button className="logout" onClick={logout}>Sign out ↗</button>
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
                <p className="muted">AIC now supports owner authentication, opportunity analysis, proposal drafts, approvals, project tracking and financial records. External actions remain disabled.</p>
              </div>
              <div className="hero-orb"><span>AI</span><small>CONTROLLED<br/>AUTONOMY</small></div>
            </div>
            <div className="metric-grid">
              <Metric title="Active Agents" value={overview?.activeAgents ?? 0} note="Registered agent roles" />
              <Metric title="Opportunities" value={overview?.opportunities ?? 0} note="Manually sourced / reviewed" />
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
                  <button onClick={() => setTab("opportunities")}>＋ Add an opportunity <span>Research a client brief</span></button>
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
              <div className="panel-head"><div><p className="eyebrow">DISCOVERY INTAKE</p><h3>Add opportunity</h3></div><Badge>Manual / approved sources</Badge></div>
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
                <p className="muted tiny">AIC will analyze the brief and queue a proposal draft. It will not scrape marketplaces or submit proposals automatically.</p>
                <button className="primary" disabled={busy}>Save & analyze opportunity →</button>
              </form>
            </section>
            <section className="panel">
              <div className="panel-head"><div><p className="eyebrow">OPPORTUNITY PIPELINE</p><h3>{opportunities.length} opportunities</h3></div></div>
              {opportunities.length === 0 ? <Empty text="Add your first client brief to begin."/> :
                <div className="opportunity-list">{opportunities.map((o) => <article className="opportunity-card" key={o.id}>
                  <div className="card-title-row"><h4>{o.title}</h4><Badge>{label(o.status)}</Badge></div>
                  <p className="muted clamp">{o.description}</p>
                  <div className="tag-row"><span>{label(o.source_name)}</span><span>{label(o.category)}</span>{o.budget_max && <span>Budget up to {money(o.budget_max,o.currency)}</span>}</div>
                  {o.fit_score != null && <div className="scores"><span>Fit <b>{o.fit_score}/100</b></span><span>Risk <b>{o.risk_score}/100</b></span><span>Time <b>{o.estimated_hours}h</b></span></div>}
                  {o.proposal_draft && <details><summary>View proposal draft</summary><pre className="proposal-text">{o.proposal_draft}</pre></details>}
                  <details className="workflow-details">
                    <summary>Research · Verify · Test</summary>
                    <div className="workflow-box">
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
          </>
        )}

        {tab === "agents" && <section className="panel"><div className="panel-head"><div><p className="eyebrow">CONTROLLED AI WORKFORCE</p><h3>Agent registry</h3></div><Badge>Template-based</Badge></div>
          <div className="agent-grid">{agents.map((a)=><article className="agent-card" key={a.agent_key}><div className="agent-icon">✳</div><div><h4>{a.name}</h4><small>{label(a.department)} · {a.agent_key}</small></div><Badge>{a.enabled?"Enabled":"Disabled"}</Badge><p className="muted">{a.role_description}</p><small className="muted">Mode: {a.mode} · No permission elevation</small></article>)}</div>
          <div className="notice-box">Agent definitions are fixed templates in this release. Agents cannot create or grant themselves new permissions, increase budgets, or switch on external execution.</div>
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
                <button className="primary small" disabled={busy} onClick={()=>perform(()=>api("/agents/optimization-review",{method:"POST",body:"{}"}),"Optimization review generated. Recommendations await your decision.")}>Run optimization review</button>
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
              <div className="notice-box">Accepting a recommendation records the decision only. AIC does not automatically change Agent permissions, model limits or budgets.</div>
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
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">WATCH-ONLY TREASURY</p><h3>Configure public wallet</h3></div><Badge>Read only</Badge></div>
              <form className="stack" onSubmit={submitWallet}>
                <label>Public EVM address<input required pattern="0x[a-fA-F0-9]{40}" value={newWallet.walletAddress} onChange={(e)=>setNewWallet({...newWallet,walletAddress:e.target.value})} placeholder="0x…"/></label>
                <label>Chain ID<input type="number" required min="1" value={newWallet.chainId} onChange={(e)=>setNewWallet({...newWallet,chainId:e.target.value})}/></label>
                <div className="form-grid"><label>Network name<input required value={newWallet.networkName} onChange={(e)=>setNewWallet({...newWallet,networkName:e.target.value})}/></label><label>Native symbol<input required value={newWallet.nativeSymbol} onChange={(e)=>setNewWallet({...newWallet,nativeSymbol:e.target.value})}/></label></div>
                <button className="primary" disabled={busy}>Save public address</button>
              </form>
              <div className="notice-box">Never enter a seed phrase, private key or keystore. AIC cannot sign or send transactions.</div>
            </section>
            <section className="panel"><div className="panel-head"><div><p className="eyebrow">WALLET STATUS</p><h3>Current treasury</h3></div><button className="secondary small" onClick={()=>perform(()=>api("/wallet/refresh",{method:"POST",body:"{}"}),"Wallet scan completed")}>↻ Refresh chain</button></div>
              {wallet?.configured ? <><div className="wallet-address">{wallet.wallet?.wallet_address}</div><div className="metric-grid compact"><Metric title="Network" value={wallet.wallet?.network_name}/><Metric title="Balance" value={wallet.wallet?.last_balance ?? "—"} note={wallet.wallet?.native_symbol}/><Metric title="Last scanned block" value={wallet.wallet?.last_scanned_block ?? "—"}/></div><small className="muted">Last check: {date(wallet.wallet?.last_checked_at)}</small></> : <Empty text="No public wallet address configured."/>}
              <div className="table-wrap"><table><thead><tr><th>Incoming transaction</th><th>Asset / amount</th><th>Block</th></tr></thead><tbody>{transactions.map((t)=><tr key={t.id}><td><code>{String(t.tx_hash).slice(0,16)}…</code></td><td>{t.amount} {t.asset_symbol}</td><td>{t.block_number}</td></tr>)}{transactions.length===0&&<tr><td colSpan={3}>No incoming native transfers indexed.</td></tr>}</tbody></table></div>
              <p className="muted tiny">Current indexer tracks native EVM coin transfers only. ERC-20 USDT/USDC event indexing is not yet enabled.</p>
            </section>
          </div>
        )}

        {tab === "email" && <section className="panel"><div className="panel-head"><div><p className="eyebrow">EMAIL ONLY</p><h3>Notification outbox</h3></div><button className="secondary small" onClick={()=>perform(()=>api("/notifications/test-email",{method:"POST",body:"{}"}),"Test email queued")}>Send test email</button></div>
          {emails.length===0?<Empty text="No email notifications yet. Configure SMTP and OWNER_NOTIFICATION_EMAIL in .env to deliver messages."/>:<div className="table-wrap"><table><thead><tr><th>Subject</th><th>Recipient</th><th>Status</th><th>Created</th></tr></thead><tbody>{emails.map((e)=><tr key={e.id}><td>{e.subject}<small>{e.last_error}</small></td><td>{e.recipient}</td><td><Badge>{label(e.status)}</Badge></td><td>{date(e.created_at)}</td></tr>)}</tbody></table></div>}
          <div className="notice-box">Telegram is not part of AIC. If mail credentials are missing, notifications are kept in WAITING_CONFIG and no success is claimed.</div>
        </section>}

        {tab === "settings" && <section className="panel"><div className="panel-head"><div><p className="eyebrow">RUNTIME CONFIGURATION</p><h3>Safety & environment</h3></div><Badge>Read only</Badge></div>
          <div className="settings-grid"><Info title="Environment" value={systemStatus?.environment || "unknown"}/><Info title="Demo mode" value={String(systemStatus?.demoMode)}/><Info title="External execution" value={String(systemStatus?.executionEnabled)}/><Info title="Authenticated owner" value={me?.email || "—"}/></div>
          <div className="notice-box danger-box"><strong>Do not enable execution yet.</strong><p>Real marketplace connectors, policy gates, sandbox execution, complete audit/approval coverage, MFA and production hardening are not all complete. Keep AIC_DEMO_MODE=true and AIC_EXECUTION_ENABLED=false.</p></div>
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
