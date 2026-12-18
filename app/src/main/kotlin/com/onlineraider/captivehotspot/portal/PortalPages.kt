package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.PortalConfig
import org.json.JSONObject

/** Server-side rendering of the built-in portal page. */
object PortalPages {

    fun esc(s: String): String = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }

    fun methodsJson(cfg: PortalConfig): JSONObject = JSONObject().apply {
        put("open", !cfg.codeRequired && !cfg.accountsEnabled)
        put("code", cfg.codeRequired)
        put("account", cfg.accountsEnabled)
        put("register", cfg.selfRegistration)
        put("approval", cfg.approvalRequired)
        put("voucher", cfg.vouchers)
        put("shopUrl", cfg.shopUrl)
    }

    /** Address under which guests can reach this portal directly (the shop sends them back here after paying). */
    fun portalUrl(): String =
        com.onlineraider.captivehotspot.CaptiveApp.graph.hotspot?.ip?.let { "http://$it:${com.onlineraider.captivehotspot.Ports.HTTP}" }.orEmpty()

    fun defaultPage(cfg: PortalConfig, lang: String = "de", logging: Boolean = false): String {
        val title = com.onlineraider.captivehotspot.data.PortalDefaults.titleFor(cfg.title, lang)
        val greeting = cfg.greeting
        val clientCfg = JSONObject().apply {
            put("methods", methodsJson(cfg))
            put("greeting", greeting)
            put("logging", logging)
            put("portal", portalUrl())
        }.toString().replace("<", "\\u003c")
        return TEMPLATE
            .replace("%%TITLE%%", esc(title))
            .replace("%%GREETING%%", esc(greeting))
            .replace("%%ACCENT%%", cfg.color.hex)
            .replace("%%CFG%%", clientCfg)
    }

    fun connectedPage(lang: String = "de"): String =
        "<!doctype html><html lang=\"$lang\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>" + Strings.tr("Verbunden", lang) + "</title></head><body style=\"font-family:sans-serif;text-align:center;padding:48px 24px\">" +
            "<h1>&#10003; " + Strings.tr("Du bist verbunden", lang) + "</h1><p>" +
            Strings.tr("Du hast bereits Internetzugriff. Lade die Seite neu, die du aufrufen wolltest.", lang) + "</p></body></html>"

    private const val TEMPLATE = """<!doctype html>
<html lang="de">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>%%TITLE%%</title>
<style>
:root{--accent:%%ACCENT%%;--bg:#f6f3fa;--card:#ffffff;--text:#1d1b20;--muted:#625b71;--border:#cac4d0;--err:#b3261e}
@media (prefers-color-scheme:dark){:root{--bg:#141218;--card:#211f26;--text:#e6e0e9;--muted:#cac4d0;--border:#49454f;--err:#f2b8b5}}
*{box-sizing:border-box}
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:var(--bg);color:var(--text);font-family:Roboto,system-ui,-apple-system,"Segoe UI",sans-serif;padding:16px}
main{width:100%;max-width:420px;background:var(--card);border-radius:28px;padding:32px 24px;box-shadow:0 1px 3px rgba(0,0,0,.2)}
.logo{width:64px;height:64px;border-radius:20px;background:var(--accent);display:flex;align-items:center;justify-content:center;margin:0 auto 16px}
.logo svg{width:36px;height:36px;fill:#fff}
h1{font-size:24px;line-height:1.25;text-align:center;margin:0 0 8px}
.greet{color:var(--muted);text-align:center;margin:0 0 24px;line-height:1.5;white-space:pre-line}
label{display:block;font-size:13px;color:var(--muted);margin:0 0 6px}
input{width:100%;height:52px;border:1px solid var(--border);border-radius:14px;padding:0 16px;font-size:16px;background:transparent;color:var(--text);margin-bottom:14px}
input:focus{outline:2px solid var(--accent);border-color:var(--accent)}
button{width:100%;height:52px;border:0;border-radius:26px;background:var(--accent);color:#fff;font-size:16px;font-weight:500;cursor:pointer}
button:disabled{opacity:.6}
button.link{background:none;color:var(--accent);height:44px;margin-top:8px}
.err{color:var(--err);min-height:20px;text-align:center;margin:12px 0 0;font-size:14px}
.badge{background:var(--accent);color:#fff;border-radius:8px;padding:4px 10px;font-size:12px;display:inline-block;margin-bottom:12px}
.ok{text-align:center}.ok .tick{font-size:56px;color:var(--accent)}
textarea{width:100%;min-height:84px;border:1px solid var(--border);border-radius:14px;padding:12px 16px;font-size:16px;background:transparent;color:var(--text);margin-bottom:14px;font-family:inherit}
textarea:focus{outline:2px solid var(--accent);border-color:var(--accent)}
.or{display:flex;align-items:center;gap:12px;margin:18px 0 6px;color:var(--muted);font-size:13px}.or:before,.or:after{content:'';flex:1;height:1px;background:var(--border)}
.hint{font-size:14px;color:var(--muted);text-align:center;margin:0 0 14px}
.note{background:var(--bg);border-radius:14px;padding:12px 16px;margin:12px 0 0;font-size:14px;color:var(--muted);text-align:center}
.usage{text-align:left;margin-top:20px}.usage .row{margin-bottom:12px;font-size:14px}
.bar{height:8px;border-radius:4px;background:var(--border);overflow:hidden;margin-top:4px}.bar i{display:block;height:100%;background:var(--accent)}
.usage small{color:var(--muted)}
[hidden]{display:none!important}
</style>
</head>
<body>
<main>
<div class="logo"><svg viewBox="0 0 24 24"><path d="M1 9l2 2c4.97-4.97 13.03-4.97 18 0l2-2C16.93 2.93 7.08 2.93 1 9zM9 17l3 3 3-3a4.237 4.237 0 00-6 0zm-4-4l2 2a7.074 7.074 0 0110 0l2-2C15.14 9.14 8.87 9.14 5 13z"/></svg></div>
<div style="text-align:center"><span class="badge" id="previewBadge" hidden>Vorschau</span></div>
<h1>%%TITLE%%</h1>
<p class="greet" id="greet">%%GREETING%%</p>

<p class="hint" id="hint" hidden></p>
<p class="hint" id="shopLine" hidden><a id="shopLink" href="#"></a></p>
<form id="loginForm" autocomplete="off">
  <div id="codeBox" hidden><label for="code" id="lblCode">Zugangscode</label><input id="code" name="code" autocapitalize="off" autocomplete="off"></div>
  <div class="or" id="orBox" hidden><span id="orTxt">oder</span></div>
  <div id="userBox" hidden>
    <label for="user" id="lblUser">Benutzername</label><input id="user" name="username" autocapitalize="off" autocomplete="username">
    <label for="pass" id="lblPass">Passwort</label><input id="pass" name="password" type="password" autocomplete="current-password">
  </div>
  <button id="go" type="submit">Verbinden</button>
</form>
<button class="link" id="toReg" type="button" hidden>Neu hier? Registrieren</button>
<form id="regForm" hidden autocomplete="off">
  <label for="rUser" id="lblRUser">Benutzername</label><input id="rUser" autocapitalize="off" autocomplete="username" required minlength="3">
  <label for="rPass" id="lblRPass">Passwort</label><input id="rPass" type="password" autocomplete="new-password" required minlength="6">
  <label for="rMail" id="lblRMail">E-Mail (optional)</label><input id="rMail" type="email" autocomplete="email">
  <div id="msgBox" hidden><label for="rMsg" id="lblRMsg">Bewerbungstext</label><textarea id="rMsg" maxlength="1000"></textarea></div>
  <button id="regGo" type="submit">Registrieren</button>
  <button class="link" id="toLogin" type="button">Zurück zur Anmeldung</button>
</form>

<div class="note" id="pendingNote" hidden></div>
<p class="err" id="err" role="alert"></p>
<div class="ok" id="ok" hidden><div class="tick">&#10003;</div><h1 id="okTitle">Du bist verbunden</h1><p class="greet" id="okText">Du kannst dieses Fenster schließen und das Internet nutzen.</p><div class="usage" id="usage" hidden></div><p class="hint" id="vInfo" hidden></p>
<div id="vCodeBox" hidden style="margin-top:14px;text-align:center"><small id="vCodeLbl"></small><div id="vCodeVal" style="font:700 1.25rem ui-monospace,monospace;letter-spacing:.04em;word-break:break-all;margin:4px 0"></div><button class="link" id="vCodeCopy" type="button"></button><p class="hint" id="vCodeHint"></p></div></div>
<p class="note" id="logNote" hidden></p>
</main>
<script>
var CFG = %%CFG%%;
var L = (navigator.language || 'de').toLowerCase().indexOf('de') === 0 ? 'de' : 'en';
var T = {
  de:{yourCode:'Dein Code',copy:'Kopieren',copied:'Kopiert',keepCode:'Notiere dir den Code: Du brauchst ihn für weitere Geräte. Auf diesem Gerät bleibst du verbunden. Diese Seite mit deinem Restvolumen erreichst du im Hotspot-WLAN jederzeit unter',vcode:'Voucher-Code',codeV:'Zugangs- oder Voucher-Code',shop:'Code kaufen',validUntil:'Gültig bis',or:'oder',hintBoth:'Gib nur den Zugangscode ein – oder melde dich mit Benutzername und Passwort an.',connect:'Verbinden',code:'Zugangscode',user:'Benutzername',pass:'Passwort',mail:'E-Mail (optional)',reg:'Registrieren',toReg:'Neu hier? Registrieren',back:'Zurück zur Anmeldung',ok:'Du bist verbunden',okText:'Du kannst dieses Fenster schließen und das Internet nutzen.',
      logNote:'Aus Sicherheitsgründen werden die aufgerufenen Domains (Websites) protokolliert.',
      pending:'Registrierung gespeichert. Ein Administrator muss dein Konto noch freigeben.',net:'Netzwerkfehler. Bitte erneut versuchen.',preview:'Vorschau',
      regMsg:'Bewerbungstext',regMsgHint:'Warum möchtest du Zugang? (z. B. Name, Zimmer, Anlass)',applied:'Bewerbung gesendet. Sobald ein Administrator sie annimmt, bist du automatisch verbunden.',
      appPending:'Deine Registrierung wird geprüft. Diese Seite aktualisiert sich automatisch.',appRejected:'Deine Registrierung wurde abgelehnt.',dataLbl:'Datenvolumen',timeLbl:'Zeit',left:'übrig',resets:'Zurückgesetzt am',limitHit:'Limit erreicht'},
  en:{yourCode:'Your code',copy:'Copy',copied:'Copied',keepCode:'Keep this code: you need it for more devices. This device stays connected. You can open this page with your remaining quota any time on the hotspot WiFi at',vcode:'Voucher code',codeV:'Access or voucher code',shop:'Buy a code',validUntil:'Valid until',or:'or',hintBoth:'Enter just the access code – or sign in with username and password.',connect:'Connect',code:'Access code',user:'Username',pass:'Password',mail:'Email (optional)',reg:'Register',toReg:'New here? Register',back:'Back to sign in',ok:'You are connected',okText:'You can close this window and use the internet.',
      logNote:'For security reasons the domains (websites) you visit are logged.',
      pending:'Registration saved. An administrator still has to approve your account.',net:'Network error. Please try again.',preview:'Preview',
      regMsg:'Application text',regMsgHint:'Why do you need access? (e.g. name, room, occasion)',applied:'Application sent. You will be connected automatically once an administrator accepts it.',
      appPending:'Your registration is being reviewed. This page updates automatically.',appRejected:'Your registration was declined.',dataLbl:'Data',timeLbl:'Time',left:'left',resets:'Resets on',limitHit:'Limit reached'}
}[L];
var M0 = CFG.methods;
function byId(i){return document.getElementById(i);}
function show(el,v){el.hidden=!v;}
byId('lblCode').textContent=(M0.voucher&&M0.code)?T.codeV:(M0.voucher?T.vcode:T.code);byId('lblUser').textContent=T.user;byId('lblPass').textContent=T.pass;
byId('lblRUser').textContent=T.user;byId('lblRPass').textContent=T.pass;byId('lblRMail').textContent=T.mail;
byId('go').textContent=T.connect;byId('regGo').textContent=T.reg;byId('toReg').textContent=T.toReg;byId('toLogin').textContent=T.back;
byId('lblRMsg').textContent=T.regMsg;byId('rMsg').placeholder=T.regMsgHint;
byId('okTitle').textContent=T.ok;byId('okText').textContent=T.okText;byId('previewBadge').textContent=T.preview;
var M = CFG.methods;
if(CFG.logging){ byId('logNote').textContent=T.logNote; show(byId('logNote'),true); }
if(!CFG.greeting){ if(L==='de'){ byId('greet').textContent = M.open ? 'Tippe auf „Verbinden“, um das WLAN zu nutzen.' : 'Bitte melde dich an, um das Internet zu nutzen.'; } else { byId('greet').textContent = M.open ? 'Tap “Connect” to use the Wi-Fi.' : 'Please sign in to use the internet.'; } }
show(byId('codeBox'), M.code || M.voucher); show(byId('userBox'), M.account);
if(M.voucher && M.shopUrl){ var su=M.shopUrl; if(CFG.portal){ su+=(su.indexOf('?')<0?'?':'&')+'portal='+encodeURIComponent(CFG.portal); } byId('shopLink').href=su; byId('shopLink').textContent=T.shop; show(byId('shopLine'),true); }
byId('orTxt').textContent=T.or; show(byId('orBox'), (M.code||M.voucher) && M.account); byId('hint').textContent=T.hintBoth; show(byId('hint'), (M.code||M.voucher) && M.account); show(byId('toReg'), M.register); show(byId('msgBox'), M.approval);
function api(path, body){
  return fetch(path,{method: body?'POST':'GET',headers:{'Content-Type':'application/json'},body: body?JSON.stringify(body):undefined,cache:'no-store'})
    .then(function(r){return r.json();});
}
var isDone=false;
function done(){ isDone=true; show(byId('loginForm'),false); show(byId('regForm'),false); show(byId('toReg'),false); show(byId('pendingNote'),false); show(byId('greet'),false); byId('err').textContent=''; show(byId('ok'),true); refreshUsage(); }
function fmtBytes(b){ var u=['B','KB','MB','GB','TB'],i=0; while(b>=1024&&i<4){b=b/1024;i++;} return (i?b.toFixed(1):String(b))+' '+u[i]; }
function fmtTime(s){ var h=Math.floor(s/3600), m=Math.floor((s%3600)/60); return h? h+' h '+m+' min' : m+' min'; }
function bar(label,used,limit,txt){ var pct=Math.min(100,Math.round(used*100/limit)); return '<div class="row"><b>'+label+'</b>: '+txt+'<div class="bar"><i style="width:'+pct+'%"></i></div></div>'; }
function renderUsage(u){
  var el=byId('usage'); if(!u||!u.enabled||(!u.data&&!u.time)){ show(el,false); return; }
  var h='';
  if(u.data){ h+=bar(T.dataLbl,u.data.usedBytes,u.data.limitBytes,fmtBytes(u.data.remainingBytes)+' '+T.left+' / '+fmtBytes(u.data.limitBytes)); }
  if(u.time){ h+=bar(T.timeLbl,u.time.usedSeconds,u.time.limitSeconds,fmtTime(u.time.remainingSeconds)+' '+T.left+' / '+fmtTime(u.time.limitSeconds)); }
  if(u.resetsAt){ h+='<small>'+T.resets+' '+new Date(u.resetsAt*1000).toLocaleString()+'</small>'; }
  el.innerHTML=h; show(el,true);
}
function copyText(t){ try{ if(navigator.clipboard&&window.isSecureContext){ navigator.clipboard.writeText(t); return true; } var a=document.createElement('textarea'); a.value=t; a.style.position='fixed'; a.style.opacity='0'; document.body.appendChild(a); a.select(); var ok=document.execCommand('copy'); document.body.removeChild(a); return ok; }catch(e){ return false; } }
function showCode(v){ var b=byId('vCodeBox'); if(!v||!v.code){ show(b,false); return; } byId('vCodeLbl').textContent=T.yourCode; byId('vCodeVal').textContent=v.code; byId('vCodeCopy').textContent=T.copy;
  byId('vCodeHint').textContent=T.keepCode+(CFG.portal?' '+CFG.portal.replace('http://',''):'')+'.'; show(b,true); }
byId('vCodeCopy').addEventListener('click',function(){ var c=byId('vCodeVal').textContent; if(copyText(c)){ byId('vCodeCopy').textContent=T.copied; setTimeout(function(){ byId('vCodeCopy').textContent=T.copy; },1500); } });
function refreshUsage(){ api('/api/status').then(function(r){ renderUsage(r.usage); showCode(r.voucher); var v=byId('vInfo'); if(r.voucher&&r.voucher.expiresAt){ v.textContent=T.validUntil+' '+new Date(r.voucher.expiresAt*1000).toLocaleString(); show(v,true);} else show(v,false); }).catch(function(){}); }
setInterval(function(){ if(isDone) refreshUsage(); },15000);
var pollTimer=null;
function applyState(s){
  if(s.registration==='pending'){ byId('pendingNote').textContent=T.appPending; show(byId('pendingNote'),true);
    if(!pollTimer){ pollTimer=setInterval(function(){ api('/api/status').then(function(r){ if(r.authenticated){ clearInterval(pollTimer); done(); } else if(r.registration!=='pending'){ clearInterval(pollTimer); pollTimer=null; applyState(r); } }).catch(function(){}); },4000); } }
  else if(s.registration==='rejected'){ byId('pendingNote').textContent=T.appRejected; show(byId('pendingNote'),true); }
  else { show(byId('pendingNote'),false); }
}
var autoCode=null; try{ autoCode=new URLSearchParams(location.search).get('code'); }catch(e){}
if(autoCode && (M.code||M.voucher)){ byId('code').value=autoCode.slice(0,80); try{ history.replaceState(null,'',location.pathname); }catch(e){} } else { autoCode=null; }
api('/api/status').then(function(s){ if(s.preview) show(byId('previewBadge'),true); if(s.authenticated && !s.preview){ done(); } else { applyState(s); if(autoCode && s.registration!=='pending'){ byId('loginForm').dispatchEvent(new Event('submit',{cancelable:true})); } if(s.usage && s.usage.exceeded && !s.preview){ byId('err').textContent=(s.usage.reason||T.limitHit); } } }).catch(function(){});
byId('loginForm').addEventListener('submit',function(e){
  e.preventDefault(); byId('err').textContent=''; byId('go').disabled=true;
  var b={}; if(M.code||M.voucher) b.code=byId('code').value.trim(); if(M.account){ b.username=byId('user').value.trim(); b.password=byId('pass').value; }
  api('/api/login',b).then(function(r){ byId('go').disabled=false; if(r.ok){ done(); } else { byId('err').textContent=r.message||'Error'; } })
   .catch(function(){ byId('go').disabled=false; byId('err').textContent=T.net; });
});
byId('toReg').addEventListener('click',function(){ show(byId('loginForm'),false); show(byId('toReg'),false); show(byId('regForm'),true); byId('err').textContent=''; });
byId('toLogin').addEventListener('click',function(){ show(byId('loginForm'),true); show(byId('toReg'),M.register); show(byId('regForm'),false); byId('err').textContent=''; });
byId('regForm').addEventListener('submit',function(e){
  e.preventDefault(); byId('err').textContent=''; byId('regGo').disabled=true;
  var b={username:byId('rUser').value.trim(),password:byId('rPass').value}; var m=byId('rMail').value.trim(); if(m) b.email=m; var t=byId('rMsg').value.trim(); if(t) b.message=t;
  api('/api/register',b).then(function(r){ byId('regGo').disabled=false;
      if(r.ok && r.authenticated){ done(); }
      else if(r.ok){ show(byId('regForm'),false); byId('pendingNote').textContent=T.applied; show(byId('pendingNote'),true); applyState({registration:'pending'}); }
      else { byId('err').textContent=r.message||'Error'; } })
   .catch(function(){ byId('regGo').disabled=false; byId('err').textContent=T.net; });
});
</script>
</body>
</html>"""
}
