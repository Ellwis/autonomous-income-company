"use client";
import { useCallback, useEffect, useState, FormEvent } from "react";
import { QRCodeSVG } from "qrcode.react";

type Period = {verifiedReceivedUsd:number; recordedExpensesUsd:number; llmCalculatedUsd:number; llmUnresolvedUsd:number; llmUnresolvedCalls:number; netOfKnownCostsUsd:number};
type Candidate = {source_key:string;display_name:string;rank:number;reason:string;admissionDecision:string;evidence_json:string};
type Report = {killSwitch:boolean; ownerCountry:string; executionEnabled:boolean; today:Period; month:Period; sources:Candidate[];
  sourceProfit:unknown[]; needsYou:unknown[]; activity:{task_type:string;status:string;created_at:string}[];
  scout:{status:string;mode:string;error_summary:string|null}[];unattributed:number};
async function api<T>(path:string, data?:unknown):Promise<T>{
  const res=await fetch("/api/aic/"+path,{method:data===undefined?"GET":"POST",credentials:"same-origin",
    cache:"no-store",headers:{"Content-Type":"application/json"},body:data===undefined?undefined:JSON.stringify(data)});
  if(!res.ok) throw Error("خطا در ارتباط با سرور ("+res.status+")");
  return res.json();
}
const usd=(n:number)=>new Intl.NumberFormat("en-US",{style:"currency",currency:"USD",maximumFractionDigits:4}).format(n);
export default function Home(){
 const [report,setReport]=useState<Report|null>(null), [loading,setLoading]=useState(true), [authed,setAuthed]=useState(false);
 const [setup,setSetup]=useState(false),[authEnabled,setAuthEnabled]=useState(true),[email,setEmail]=useState(""),[password,setPassword]=useState(""),[totp,setTotp]=useState("");
 const [qr,setQr]=useState(""),[error,setError]=useState(""),[busy,setBusy]=useState(false);
 const refresh=useCallback(async()=>{try{setReport(await api<Report>("autonomy"));setError("");}catch(e){setError(String(e));}},[]);
 useEffect(()=>{let mounted=true;(async()=>{try{
  const state=await api<{setupRequired:boolean;authenticationEnabled:boolean}>("auth/status");
  if(!mounted)return;
  setSetup(state.setupRequired);setAuthEnabled(state.authenticationEnabled!==false);
  if(state.authenticationEnabled===false || await api("auth/me").catch(()=>null)){setAuthed(true);await refresh();}
 }catch(e){if(mounted)setError(String(e));}finally{if(mounted)setLoading(false);}})();return()=>{mounted=false;};},[refresh]);
 useEffect(()=>{if(!authed)return;const id=setInterval(refresh,30000);return()=>clearInterval(id);},[authed,refresh]);
 async function authenticate(e:FormEvent){e.preventDefault();setBusy(true);setError("");try{
  if(setup){const result=await api<{otpAuthUri:string}>("auth/setup",{email,password});setQr(result.otpAuthUri);setSetup(false);}
  else {await api("auth/login",{email,password,totpCode:totp});setAuthed(true);setQr("");await refresh();}
  setPassword("");setTotp("");
 }catch(e){setError(String(e));}finally{setBusy(false);}}
 async function toggle(){if(!report)return;setBusy(true);try{setReport(await api<Report>("autonomy/kill-switch",{enabled:!report.killSwitch}));}catch(e){setError(String(e));}finally{setBusy(false);}}
 if(loading)return <main className="aic-autonomy" dir="rtl">در حال اتصال...</main>;
 if(!authed)return <main className="aic-autonomy" dir="rtl"><section className="autonomy-panel auth-card">
  <h1>AIC · ورود مالک</h1>{qr&&<div><p>کد را با Google Authenticator اسکن کنید.</p><QRCodeSVG value={qr} size={200} includeMargin/></div>}
  <form className="stack" onSubmit={authenticate}>
   <label>ایمیل<input type="email" required value={email} onChange={e=>setEmail(e.target.value)} /></label>
   <label>رمز عبور<input type="password" required minLength={setup?14:1} value={password} onChange={e=>setPassword(e.target.value)} /></label>
   {!setup&&<label>کد شش رقمی<input value={totp} inputMode="numeric" pattern="[0-9]{6}" required onChange={e=>setTotp(e.target.value)} /></label>}
   <button className="primary" disabled={busy}>{setup?"ساخت حساب مالک":"ورود امن"}</button>
  </form>{error&&<p role="alert">{error}</p>}</section></main>;
 return <main className="aic-autonomy" dir="rtl">
  <header className="autonomy-head"><div><small>شرکت درآمدزای خودمختار</small><h1 dir="ltr">AIC.</h1></div>
   <div className="autonomy-actions"><button onClick={refresh}>به‌روزرسانی</button>{authEnabled&&<button onClick={async()=>{try{await api("auth/logout",{});setAuthed(false);setReport(null);}catch(e){setError(String(e));}}}>خروج</button>}</div>
  </header>
  {error&&<p role="alert" className="alert error">{error}</p>}
  {!report?<p>گزارش در دسترس نیست؛ اجرای درآمدزا متوقف است.</p>:<>
   <section className="autonomy-panel autonomy-stop"><div><small>وضعیت اجرای واقعی</small><h2>{report.executionEnabled?"فعال":"متوقف — هیچ منبع تأییدشده‌ای وجود ندارد"}</h2><p>کشور مالک: {report.ownerCountry||"تنظیم نشده"} · کیف پول فقط مشاهده</p></div>
   <button className={report.killSwitch?"primary":"danger"} disabled={busy||!authEnabled} onClick={toggle}>{report.killSwitch?"توقف اضطراری: روشن":"توقف اضطراری: خاموش"}</button></section>
   <div className="autonomy-grid">{[["امروز",report.today],["این ماه",report.month]].map(([name,p])=>{
    const period=p as Period;return <section key={String(name)} className="autonomy-panel"><small>خالص از هزینه‌های ثبت‌شده · {String(name)}</small><strong className="autonomy-money" dir="ltr">{usd(period.netOfKnownCostsUsd)}</strong>
     <p>دریافت واقعاً تأییدشده: <b dir="ltr">{usd(period.verifiedReceivedUsd)}</b></p><p>هزینه ثبت‌شده: <span dir="ltr">{usd(period.recordedExpensesUsd)}</span> · مدل: <span dir="ltr">{usd(period.llmCalculatedUsd)}</span></p>
     {period.llmUnresolvedCalls>0&&<p>رزرو نامشخص: <span dir="ltr">{usd(period.llmUnresolvedUsd)}</span></p>}</section>;
   })}</div>
   <p className="muted">هزینه ثبت‌نشده یا ارزی نامعلوم صفر فرض نمی‌شود. فقط تراکنش مرتبط با پرداخت مورد انتظار در درآمد منظور می‌شود. دریافتی بدون انتساب: {report.unattributed}</p>
   <section className="autonomy-panel"><h2>نیازمند تصمیم تو</h2><p>{report.needsYou.length===0?"موردی وجود ندارد. هیچ منبعی از دروازه پذیرش عبور نکرده است.":report.needsYou.length+" مورد نیازمند تصمیم"}</p></section>
   <section className="autonomy-panel"><h2>سود هر منبع</h2><p>هنوز منبع فعال و پرداخت تأییدشده‌ای وجود ندارد.</p></section>
   <section className="autonomy-panel"><h2>بررسی منابع درآمدی <span className="autonomy-count">{report.sources.length}</span></h2>
     {report.sources.map(s=><details className="autonomy-source" key={s.source_key}><summary><span dir="ltr">{s.rank}. {s.display_name}</span><b>{s.admissionDecision==="QUALIFIED"?"واجد شرایط":"رد شده"}</b></summary><p>{s.reason}</p>
       {(()=>{try{return Array.from(new Set<string>(Object.values(JSON.parse(s.evidence_json)).flat() as string[])).map(url=><a key={url} href={url} target="_blank" rel="noopener noreferrer" dir="ltr">{new URL(url).hostname} ↗</a>);}catch{return null;}})()}</details>)}
   </section>
   <section className="autonomy-panel"><h2>فعالیت ایجنت‌ها</h2>{report.activity.length?report.activity.map((a,i)=><div className="autonomy-log" key={i}><span dir="ltr">{a.task_type}</span><b>{a.status}</b><time>{new Date(a.created_at).toLocaleString("fa-IR")}</time></div>):<p>هنوز فعالیتی ثبت نشده.</p>}
    {report.scout[0]&&<p>آخرین Scout: {report.scout[0].status} · {report.scout[0].mode}{report.scout[0].error_summary&&<span role="alert"> — {report.scout[0].error_summary}</span>}</p>}</section>
  </>}
 </main>;
}
