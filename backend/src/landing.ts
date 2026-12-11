export const LANDING_HTML = `<!doctype html>
<html lang="en">
  <head>
    <meta charset="utf-8"/>
    <meta name="viewport" content="width=device-width, initial-scale=1"/>
    <title>BlazeHost Server Manager</title>
    <style>
      :root { color-scheme: dark; }
      * { box-sizing: border-box; }
      body { margin:0; min-height:100vh; font-family:Georgia,"Times New Roman",serif; background:#1b1410; color:#f4e6c8; }
      header { padding:18px 20px 8px; border-bottom:1px solid #8a5a24; display:flex; justify-content:space-between; align-items:center; gap:12px; }
      h1 { margin:0; color:#7cfc7c; font-size:22px; }
      main { width:min(920px, calc(100% - 32px)); margin:20px auto 40px; }
      .card { border:2px solid #8a5a24; background:#2a1d14; padding:18px; margin:0 0 16px; }
      p, label { color:#d7c4a3; }
      .ok { color:#9ae6a0; }
      .err { color:#ff8a8a; }
      input, select, textarea, button, pre { font: inherit; }
      input, select { width:100%; background:#1b1410; color:#f4e6c8; border:1px solid #8a5a24; padding:8px; margin:0 0 10px; }
      button { background:#3d2a1c; color:#ffe08a; border:1px solid #c48a3a; padding:8px 12px; cursor:pointer; }
      button:hover { background:#4a3424; }
      .row { display:flex; gap:8px; flex-wrap:wrap; }
      .row > * { flex:1; min-width:120px; }
      pre { background:#140f0c; border:1px solid #8a5a24; padding:10px; height:280px; overflow:auto; white-space:pre-wrap; word-break:break-word; color:#c8f7c8; font-family:ui-monospace,Consolas,monospace; font-size:12px; }
      .muted { color:#a89070; font-size:14px; }
      a { color:#7cfc7c; }
    </style>
  </head>
  <body>
    <header>
      <h1>BlazeHost</h1>
      <div id="who" class="muted">Sign in with your Minecraft-mod username</div>
    </header>
    <main>
      <p class="muted">This panel talks to the same BlazeHost API the Minecraft mod uses. It does not replace in-game hosting. Keep the mod API URL on auto.</p>
      <section id="auth" class="card">
        <p>Login or register</p>
        <input id="username" autocomplete="username" placeholder="Username"/>
        <input id="password" type="password" autocomplete="current-password" placeholder="Password (8+ characters)"/>
        <div class="row">
          <button id="loginBtn" type="button">Login</button>
          <button id="registerBtn" type="button">Register</button>
          <button id="logoutBtn" type="button">Logout</button>
        </div>
        <p id="authStatus" class="err"></p>
      </section>
      <section id="create" class="card" hidden>
        <p>Create a dedicated server</p>
        <input id="name" placeholder="Server name"/>
        <div class="row">
          <select id="software">
            <option value="paper">paper</option>
            <option value="vanilla" selected>vanilla</option>
          </select>
          <input id="version" placeholder="Minecraft version" value="1.21.11"/>
        </div>
        <button id="createBtn" type="button">Create Server</button>
        <p id="createStatus" class="ok"></p>
      </section>
      <section id="list" class="card" hidden>
        <div class="row">
          <p>Your servers</p>
          <button id="refreshBtn" type="button">Refresh</button>
        </div>
        <div id="servers"></div>
      </section>
      <section id="consoleCard" class="card" hidden>
        <p id="consoleTitle">Console</p>
        <pre id="consoleOut">(open a server console)</pre>
        <div class="row">
          <input id="consoleIn" placeholder="say Hello"/>
          <button id="sendBtn" type="button">Send command</button>
        </div>
      </section>
    </main>
    <script>
      const DISCOVERY = "https://raw.githubusercontent.com/vladgaming166-prog/BlazeHost-mod/cursor/blazehost-complete-mod-b244/dist/servers.json";
      let apiBase = "";
      let token = localStorage.getItem("blazehostToken") || "";
      let activeId = "";
      let pollTimer = 0;

      function $(id) { return document.getElementById(id); }
      function escapeHtml(value) {
        return String(value == null ? "" : value)
          .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
      }
      function isLocalApiHost() {
        var h = location.hostname;
        return h === "127.0.0.1" || h === "localhost" || h.endsWith(".trycloudflare.com");
      }
      async function resolveApi() {
        if (isLocalApiHost()) {
          apiBase = "";
          return;
        }
        var res = await fetch(DISCOVERY + "?t=" + Date.now());
        var json = await res.json();
        apiBase = String(json.apiBaseUrl || "").replace(/\\/$/, "");
      }
      async function api(method, path, body, auth) {
        var headers = { "Accept": "application/json" };
        if (auth && token) headers.Authorization = "Bearer " + token;
        if (body) headers["Content-Type"] = "application/json";
        var res = await fetch(apiBase + path, {
          method: method,
          headers: headers,
          body: body ? JSON.stringify(body) : undefined
        });
        var json = {};
        try { json = await res.json(); } catch (e) { json = {}; }
        if (!res.ok) throw new Error(json.error || ("HTTP " + res.status));
        return json;
      }
      function setSession(next) {
        token = next && next.token ? next.token : "";
        if (token) localStorage.setItem("blazehostToken", token); else localStorage.removeItem("blazehostToken");
        $("who").textContent = token && next && next.user ? ("Signed in as " + next.user.username) : "Signed out";
        $("create").hidden = !token;
        $("list").hidden = !token;
        $("consoleCard").hidden = !token;
        if (token) refreshServers(); else $("servers").innerHTML = "";
      }
      async function loginOrRegister(register) {
        $("authStatus").textContent = "";
        try {
          var path = register ? "/v1/auth/register" : "/v1/auth/login";
          var session = await api("POST", path, { username: $("username").value.trim(), password: $("password").value }, false);
          setSession(session);
        } catch (e) {
          $("authStatus").textContent = e.message;
        }
      }
      async function refreshServers() {
        if (!token) return;
        try {
          var data = await api("GET", "/v1/cloud/servers", null, true);
          var html = "";
          (data.servers || []).forEach(function (server) {
            html += '<div class="card"><p><strong>' + escapeHtml(server.name) + '</strong> · ' +
              escapeHtml(server.status) + (server.hostname ? ' · ' + escapeHtml(server.hostname) : '') +
              (server.errorMessage ? '<br><span class="err">' + escapeHtml(server.errorMessage) + '</span>' : '') +
              '</p><div class="row">' +
              '<button type="button" data-act="start" data-id="' + escapeHtml(server.id) + '">Start</button>' +
              '<button type="button" data-act="stop" data-id="' + escapeHtml(server.id) + '">Stop</button>' +
              '<button type="button" data-act="console" data-id="' + escapeHtml(server.id) + '" data-name="' + escapeHtml(server.name) + '">Console</button>' +
              '<button type="button" data-act="delete" data-id="' + escapeHtml(server.id) + '">Delete</button>' +
              '</div></div>';
          });
          $("servers").innerHTML = html || '<p class="muted">No servers yet.</p>';
        } catch (e) {
          $("servers").innerHTML = '<p class="err">' + escapeHtml(e.message) + '</p>';
        }
      }
      async function openConsole(id, name) {
        activeId = id;
        $("consoleTitle").textContent = "Console · " + name;
        $("consoleCard").hidden = false;
        await loadConsole();
        if (pollTimer) clearInterval(pollTimer);
        pollTimer = setInterval(loadConsole, 2500);
      }
      async function loadConsole() {
        if (!activeId) return;
        try {
          var data = await api("GET", "/v1/cloud/servers/" + activeId + "/console", null, true);
          $("consoleOut").textContent = (data.lines || []).join("\\n") || "(no output yet)";
          $("consoleOut").scrollTop = $("consoleOut").scrollHeight;
        } catch (e) {
          $("consoleOut").textContent = e.message;
        }
      }
      $("loginBtn").onclick = function () { loginOrRegister(false); };
      $("registerBtn").onclick = function () { loginOrRegister(true); };
      $("logoutBtn").onclick = function () { setSession(null); };
      $("refreshBtn").onclick = refreshServers;
      $("createBtn").onclick = async function () {
        $("createStatus").textContent = "Creating...";
        try {
          await api("POST", "/v1/cloud/servers", {
            name: $("name").value.trim(),
            software: $("software").value,
            mcVersion: $("version").value.trim() || "1.21.11",
            visibility: "private",
            maxPlayers: 20
          }, true);
          $("createStatus").textContent = "Provisioning. Refresh in a few seconds for the join IP.";
          refreshServers();
        } catch (e) {
          $("createStatus").textContent = e.message;
        }
      };
      $("servers").onclick = async function (event) {
        var btn = event.target.closest("button");
        if (!btn) return;
        var id = btn.getAttribute("data-id");
        var act = btn.getAttribute("data-act");
        try {
          if (act === "start") await api("POST", "/v1/cloud/servers/" + id + "/start", {}, true);
          if (act === "stop") await api("POST", "/v1/cloud/servers/" + id + "/stop", {}, true);
          if (act === "delete") await api("DELETE", "/v1/cloud/servers/" + id, null, true);
          if (act === "console") return openConsole(id, btn.getAttribute("data-name") || "server");
          refreshServers();
        } catch (e) {
          alert(e.message);
        }
      };
      $("sendBtn").onclick = async function () {
        if (!activeId) return;
        var command = $("consoleIn").value.trim();
        if (!command) return;
        try {
          await api("POST", "/v1/cloud/servers/" + activeId + "/console", { command: command }, true);
          $("consoleIn").value = "";
          loadConsole();
        } catch (e) {
          $("consoleOut").textContent = e.message;
        }
      };
      $("consoleIn").addEventListener("keydown", function (event) {
        if (event.key === "Enter") $("sendBtn").click();
      });
      resolveApi().then(function () {
        if (token) {
          api("GET", "/v1/me", null, true).then(function (user) {
            setSession({ token: token, user: user });
          }).catch(function () { setSession(null); });
        }
      }).catch(function (e) {
        $("authStatus").textContent = e.message || "Could not reach BlazeHost.";
      });
    </script>
  </body>
</html>`;
