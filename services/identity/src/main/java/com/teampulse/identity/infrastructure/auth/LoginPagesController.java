package com.teampulse.identity.infrastructure.auth;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * Server-rendered pages of the sign-in flow, owned by the Authorization Server: credentials are typed here, on
 * identity-service, never into the SPA or the BFF (OAuth 2.1 / BFF pattern, ADR-005). No JavaScript, so the
 * page works under {@code script-src 'self'}; the only echoed input (the email after a failed attempt) is
 * HTML-escaped.
 */
@RestController
public class LoginPagesController {

    static final String LAST_EMAIL = "tp.login.email";

    @GetMapping(value = AuthorizationServerConfig.LOGIN_PAGE, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> login(CsrfToken csrf, HttpSession session,
                                        @RequestParam(required = false) String error,
                                        @RequestParam(required = false) String logout) {
        Object last = session.getAttribute(LAST_EMAIL);
        session.removeAttribute(LAST_EMAIL);
        String email = last == null ? "" : HtmlUtils.htmlEscape(last.toString());

        String notice = "";
        if ("locked".equals(error)) {
            notice = alert("error", "Too many attempts. For your security this account is locked for a few minutes.");
        } else if (error != null) {
            notice = alert("error", "That email and password don’t match. Check them and try again.");
        } else if (logout != null) {
            notice = alert("info", "You’re signed out.");
        }

        String html = PAGE
                .replace("{{notice}}", notice)
                .replace("{{email}}", email)
                .replace("{{autofocusEmail}}", email.isEmpty() ? "autofocus" : "")
                .replace("{{autofocusPassword}}", email.isEmpty() ? "" : "autofocus")
                .replace("{{csrfName}}", csrf.getParameterName())
                .replace("{{csrfToken}}", HtmlUtils.htmlEscape(csrf.getToken()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(html);
    }

    private static String alert(String kind, String text) {
        return "<div class=\"alert " + kind + "\" role=\"" + ("error".equals(kind) ? "alert" : "status") + "\">"
                + text + "</div>";
    }

    private static final String STYLE = """
            <style>
            :root{color-scheme:light dark;--bg:#f6f7f6;--surface:#fff;--border:#e3e7e5;--strong:#cfd5d2;--text:#111816;
            --text2:#56615c;--text3:#87918c;--accent:#0f766e;--accent-h:#0c5f59;--accent-fg:#fff;--danger:#c4320a;
            --danger-soft:#fdece7;--info-soft:#e5f3f0;--ring:rgb(15 118 110/.18)}
            @media (prefers-color-scheme:dark){:root{--bg:#0c0f0e;--surface:#121716;--border:#232b28;--strong:#313b37;
            --text:#edf1ef;--text2:#a2aca7;--text3:#6f7a75;--accent:#2dd4bf;--accent-h:#5eead4;--accent-fg:#04201d;
            --danger:#ff7a59;--danger-soft:rgb(255 122 89/.12);--info-soft:rgb(45 212 191/.12);--ring:rgb(45 212 191/.2)}}
            *{box-sizing:border-box}
            body{margin:0;min-height:100vh;display:grid;grid-template-columns:1.1fr 1fr;background:var(--bg);color:var(--text);
            font:15px/1.5 "Inter",ui-sans-serif,system-ui,-apple-system,"Segoe UI",sans-serif;-webkit-font-smoothing:antialiased}
            .art{position:relative;overflow:hidden;background:linear-gradient(150deg,#0b4f4a 0%,#0f766e 55%,#115e59 100%)}
            .art>svg{position:absolute;inset:0;width:100%;height:100%}
            .brand svg,.mbrand svg{flex:none;display:block}
            .brand{position:absolute;left:40px;top:36px;display:flex;align-items:center;gap:10px;color:#fff;font-weight:650;letter-spacing:-.02em}
            .panel{display:grid;place-items:center;padding:32px}
            .card{width:min(380px,100%)}
            .mbrand{display:none;align-items:center;gap:10px;font-weight:650;margin-bottom:28px}
            h1{font-size:30px;letter-spacing:-.03em;margin:0 0 6px}
            .lead{color:var(--text2);margin:0 0 24px}
            form{display:grid;gap:16px}
            label{display:grid;gap:6px;font-size:13px;font-weight:500}
            input{height:42px;padding:0 12px;border:1px solid var(--strong);border-radius:10px;background:var(--surface);
            color:var(--text);font:inherit}
            input:focus{outline:none;border-color:var(--accent);box-shadow:0 0 0 3px var(--ring)}
            .btn{display:flex;align-items:center;justify-content:center;height:44px;border-radius:10px;font-weight:600;
            text-decoration:none;border:1px solid transparent;cursor:pointer;font:inherit;font-weight:600}
            .primary{background:var(--accent);color:var(--accent-fg)}
            .primary:hover{background:var(--accent-h)}
            .secondary{background:var(--surface);border-color:var(--strong);color:var(--text)}
            .alert{padding:10px 12px;border-radius:10px;font-size:14px;margin-bottom:16px}
            .alert.error{background:var(--danger-soft);color:var(--danger)}
            .alert.info{background:var(--info-soft);color:var(--text)}
            .foot{margin-top:22px;color:var(--text3);font-size:13px}
            @media (max-width:860px){body{grid-template-columns:1fr}.art{display:none}.mbrand{display:flex}}
            </style>
            """;

    /** The TeamPulse mark: on the teal art panel (white tile) and on the plain panel (teal tile, mobile). */
    private static final String LOGO_ON_ART = """
            <svg width="30" height="30" viewBox="0 0 32 32" aria-hidden="true"><rect width="32" height="32" rx="9" fill="#fff"/>
            <path d="M6 17h5l2.5-6 4 11 3-8 1.5 3H26" fill="none" stroke="#0f766e" stroke-width="2.4" stroke-linecap="round"
            stroke-linejoin="round"/></svg>""";

    private static final String LOGO = """
            <svg width="30" height="30" viewBox="0 0 32 32" aria-hidden="true"><rect width="32" height="32" rx="9" fill="#0f766e"/>
            <path d="M6 17h5l2.5-6 4 11 3-8 1.5 3H26" fill="none" stroke="#fff" stroke-width="2.4" stroke-linecap="round"
            stroke-linejoin="round"/></svg>""";

    private static final String SHELL = """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"><title>Sign in · TeamPulse</title>
            """ + STYLE + """
            </head><body>
            <section class="art" aria-hidden="true">
            <svg viewBox="0 0 600 600" preserveAspectRatio="xMidYMid slice">
            <circle cx="300" cy="300" r="90" fill="none" stroke="#fff" stroke-opacity=".13" stroke-width="1.5"/>
            <circle cx="300" cy="300" r="152" fill="none" stroke="#fff" stroke-opacity=".11" stroke-width="1.5"/>
            <circle cx="300" cy="300" r="214" fill="none" stroke="#fff" stroke-opacity=".09" stroke-width="1.5"/>
            <circle cx="300" cy="300" r="276" fill="none" stroke="#fff" stroke-opacity=".07" stroke-width="1.5"/>
            <path d="M40 300h150l30-70 50 150 40-120 22 40h228" fill="none" stroke="#fff" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/>
            </svg><div class="brand">""" + LOGO_ON_ART + """
            TeamPulse</div></section>
            <main class="panel"><div class="card"><div class="mbrand">""" + LOGO + """
            TeamPulse</div>
            {{body}}
            </div></main></body></html>
            """;

    private static final String PAGE = SHELL.replace("{{body}}", """
            <h1>Welcome back</h1>
            <p class="lead">Sign in to TeamPulse with your work email.</p>
            {{notice}}
            <form method="post" action="/auth/login" novalidate>
              <input type="hidden" name="{{csrfName}}" value="{{csrfToken}}">
              <label>Work email
                <input type="email" name="email" value="{{email}}" autocomplete="username" required {{autofocusEmail}}>
              </label>
              <label>Password
                <input type="password" name="password" autocomplete="current-password" required {{autofocusPassword}}>
              </label>
              <button class="btn primary" type="submit">Sign in</button>
            </form>
            <p class="foot">Forgot your password? Ask your TeamPulse administrator to reset it.</p>
            """);
}
