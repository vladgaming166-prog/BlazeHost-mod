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
      main { width:min(1080px, calc(100% - 32px)); margin:20px auto 40px; }
      .card { border:2px solid #8a5a24; background:#2a1d14; padding:16px; margin:0 0 16px; }
      p, label { color:#d7c4a3; }
      .ok { color:#9ae6a0; }
      .err { color:#ff8a8a; }
      input, select, textarea, button, pre { font: inherit; }
      input, select, textarea { width:100%; background:#1b1410; color:#f4e6c8; border:1px solid #8a5a24; padding:8px; margin:0 0 10px; }
      textarea { min-height:220px; font-family:ui-monospace,Consolas,monospace; font-size:12px; }
      button { background:#3d2a1c; color:#ffe08a; border:1px solid #c48a3a; padding:8px 12px; cursor:pointer; }
      button:hover { background:#4a3424; }
      button.active { background:#4a3424; outline:1px solid #7cfc7c; }
      .row { display:flex; gap:8px; flex-wrap:wrap; }
      .row > * { flex:1; min-width:110px; }
      pre { background:#140f0c; border:1px solid #8a5a24; padding:10px; height:280px; overflow:auto; white-space:pre-wrap; word-break:break-word; color:#c8f7c8; font-family:ui-monospace,Consolas,monospace; font-size:12px; }
      .muted { color:#a89070; font-size:14px; }
      a { color:#7cfc7c; }
      table { width:100%; border-collapse:collapse; font-size:14px; }
      td, th { text-align:left; padding:6px 4px; border-bottom:1px solid #4a3424; }
      .tabs { display:flex; gap:6px; flex-wrap:wrap; margin:0 0 12px; }
      .ip { color:#7cfc7c; font-family:ui-monospace,Consolas,monospace; }
      #panel { display:none; }
    </style>
  </head>
  <body>
    <header>
      <h1>BlazeHost</h1>
      <div id="who" class="muted">Sign in with your Minecraft-mod username</div>
    </header>
    <main>
      <p class="muted">Server manager: create a world, copy the join IP, use the live console, edit files, and back up the world.</p>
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
      <section id="panel" class="card">
        <p id="panelTitle">Server</p>
        <p id="panelIp" class="muted"></p>
        <div class="tabs">
          <button type="button" data-tab="console" class="active">Console</button>
          <button type="button" data-tab="files">File manager</button>
          <button type="button" data-tab="settings">Settings</button>
          <button type="button" data-tab="players">Players</button>
          <button type="button" data-tab="backups">Backups</button>
        </div>
        <div id="tab-console">
          <pre id="consoleOut">(open a server console)</pre>
          <div class="row">
            <input id="consoleIn" placeholder="say Hello  or  list"/>
            <button id="sendBtn" type="button">Send command</button>
          </div>
        </div>
        <div id="tab-files" hidden>
          <p class="muted" id="filePath">/</p>
          <div class="row">
            <button type="button" id="fileUp">Up</button>
            <button type="button" id="fileReload">Reload folder</button>
          </div>
          <div id="fileList"></div>
          <p id="fileName" class="muted"></p>
          <textarea id="fileEditor" spellcheck="false"></textarea>
          <div class="row">
            <button type="button" id="fileSave">Save file</button>
          </div>
          <p id="fileStatus" class="ok"></p>
        </div>
        <div id="tab-settings" hidden>
          <div class="row">
            <label>MOTD<input id="propMotd"/></label>
            <label>Difficulty
              <select id="propDifficulty">
                <option>peaceful</option>
                <option selected>normal</option>
                <option>easy</option>
                <option>hard</option>
              </select>
            </label>
          </div>
          <div class="row">
            <label>Gamemode
              <select id="propGamemode">
                <option selected>survival</option>
                <option>creative</option>
                <option>adventure</option>
                <option>spectator</option>
              </select>
            </label>
            <label>Max players<input id="propMax" type="number" min="2" max="80"/></label>
          </div>
          <div class="row">
            <label>View distance<input id="propView" type="number" min="2" max="16"/></label>
            <label>Whitelist
              <select id="propWhite">
                <option value="false">off</option>
                <option value="true">on</option>
              </select>
            </label>
          </div>
          <button type="button" id="saveProps">Save settings</button>
          <p id="propStatus" class="ok"></p>
        </div>
        <div id="tab-players" hidden>
          <div class="row">
            <button type="button" id="refreshPlayers">Refresh players</button>
          </div>
          <div id="playerList"></div>
        </div>
        <div id="tab-backups" hidden>
          <div class="row">
            <button type="button" id="makeBackup">Create world backup</button>
            <button type="button" id="refreshBackups">Refresh backups</button>
          </div>
          <div id="backupList"></div>
          <p id="backupStatus" class="ok"></p>
        </div>
      </section>
    </main>
    <script>
      var token = localStorage.getItem("blazehostToken") || "";
      var activeId = "";
      var pollTimer = 0;
      var fileDir = ".";
      var filePath = "";
      var remote = "";

      function $(id) { return document.getElementById(id); }
      function escapeHtml(value) {
        return String(value == null ? "" : value)
          .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
      }
      function endpoint(path) { return remote + path; }
      async function api(method, path, body, auth) {
        var headers = { "Accept": "application/json" };
        if (auth && token) headers.Authorization = "Bearer " + token;
        if (body) headers["Content-Type"] = "application/json";
        var res = await fetch(endpoint(path), {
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
        if (!token) {
          $("panel").style.display = "none";
          $("servers").innerHTML = "";
          return;
        }
        refreshServers();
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
              escapeHtml(server.status) +
              (server.joinCode ? ' · join code <span class="ip">' + escapeHtml(server.joinCode) + '</span>' : '') +
              (server.hostname ? ' · IP <span class="ip">' + escapeHtml(server.hostname) + '</span>' : '') +
              (server.errorMessage ? '<br><span class="err">' + escapeHtml(server.errorMessage) + '</span>' : '') +
              '</p><div class="row">' +
              '<button type="button" data-act="start" data-id="' + escapeHtml(server.id) + '">Start</button>' +
              '<button type="button" data-act="stop" data-id="' + escapeHtml(server.id) + '">Stop</button>' +
              '<button type="button" data-act="restart" data-id="' + escapeHtml(server.id) + '">Restart</button>' +
              '<button type="button" data-act="manage" data-id="' + escapeHtml(server.id) + '" data-name="' + escapeHtml(server.name) + '" data-host="' + escapeHtml(server.hostname || "") + '" data-code="' + escapeHtml(server.joinCode || "") + '">Manage</button>' +
              '<button type="button" data-act="copy" data-host="' + escapeHtml(server.joinCode || server.hostname || "") + '">Copy join code</button>' +
              '<button type="button" data-act="delete" data-id="' + escapeHtml(server.id) + '">Delete</button>' +
              '</div></div>';
          });
          $("servers").innerHTML = html || '<p class="muted">No servers yet.</p>';
        } catch (e) {
          $("servers").innerHTML = '<p class="err">' + escapeHtml(e.message) + '</p>';
        }
      }
      function showTab(name) {
        ["console", "files", "settings", "players", "backups"].forEach(function (tab) {
          $("tab-" + tab).hidden = tab !== name;
        });
        document.querySelectorAll(".tabs button").forEach(function (btn) {
          btn.classList.toggle("active", btn.getAttribute("data-tab") === name);
        });
      }
      async function openManage(id, name, host, code) {
        activeId = id;
        $("panel").style.display = "block";
        $("panelTitle").textContent = "Manage · " + name;
        $("panelIp").innerHTML = (code ? ('Join in Minecraft with BlazeHost using code <span class="ip">' + escapeHtml(code) + '</span>. ') : '') +
          (host ? ('Direct IP: <span class="ip">' + escapeHtml(host) + '</span>') : 'This host has no public Minecraft port — use the join code.');
        showTab("console");
        fileDir = ".";
        await loadConsole();
        if (pollTimer) clearInterval(pollTimer);
        pollTimer = setInterval(loadConsole, 2000);
      }
      async function loadConsole() {
        if (!activeId) return;
        try {
          var data = await api("GET", "/v1/cloud/servers/" + activeId + "/console", null, true);
          $("consoleOut").textContent = (data.lines || []).join(String.fromCharCode(10)) || "(no output yet)";
          $("consoleOut").scrollTop = $("consoleOut").scrollHeight;
        } catch (e) {
          $("consoleOut").textContent = e.message;
        }
      }
      async function loadFiles() {
        if (!activeId) return;
        $("filePath").textContent = "/" + (fileDir === "." ? "" : fileDir);
        var data = await api("GET", "/v1/cloud/servers/" + activeId + "/files?path=" + encodeURIComponent(fileDir), null, true);
        var html = "<table><tr><th>Name</th><th>Size</th><th></th></tr>";
        (data.entries || []).forEach(function (entry) {
          html += "<tr><td>" + escapeHtml(entry.name) + (entry.dir ? "/" : "") + "</td><td>" + (entry.dir ? "" : entry.size) + "</td><td>" +
            (entry.dir
              ? '<button type="button" data-open="' + escapeHtml(entry.path) + '">Open</button>'
              : '<button type="button" data-edit="' + escapeHtml(entry.path) + '">Edit</button> <button type="button" data-del="' + escapeHtml(entry.path) + '">Delete</button>') +
            "</td></tr>";
        });
        $("fileList").innerHTML = html + "</table>";
      }
      async function loadSettings() {
        if (!activeId) return;
        var data = await api("GET", "/v1/cloud/servers/" + activeId + "/properties", null, true);
        var p = data.properties || {};
        $("propMotd").value = p.motd || "";
        $("propDifficulty").value = p.difficulty || "normal";
        $("propGamemode").value = p.gamemode || "survival";
        $("propMax").value = p["max-players"] || 20;
        $("propView").value = p["view-distance"] || 8;
        $("propWhite").value = p["white-list"] || "false";
      }
      async function loadPlayers() {
        if (!activeId) return;
        var data = await api("GET", "/v1/cloud/servers/" + activeId + "/players", null, true);
        var names = data.players || [];
        $("playerList").innerHTML = names.length
          ? "<ul>" + names.map(function (n) { return "<li>" + escapeHtml(n) + "</li>"; }).join("") + "</ul>"
          : '<p class="muted">No players in the last cache. Start the server and click Refresh players.</p>';
      }
      async function loadBackups() {
        if (!activeId) return;
        var data = await api("GET", "/v1/cloud/servers/" + activeId + "/backups", null, true);
        var html = "";
        (data.backups || []).forEach(function (row) {
          html += '<p>' + escapeHtml(row.label) + ' · ' + escapeHtml(row.sizeBytes || row.size_bytes || 0) + ' bytes · <button type="button" data-dl="' + escapeHtml(row.id) + '">Download</button></p>';
        });
        $("backupList").innerHTML = html || '<p class="muted">No backups yet.</p>';
      }
      $("loginBtn").onclick = function () { loginOrRegister(false); };
      $("registerBtn").onclick = function () { loginOrRegister(true); };
      $("logoutBtn").onclick = function () { setSession(null); };
      $("refreshBtn").onclick = refreshServers;
      $("createBtn").onclick = async function () {
        $("createStatus").textContent = "Creating... first start can take a minute while the jar downloads.";
        try {
          await api("POST", "/v1/cloud/servers", {
            name: $("name").value.trim(),
            software: $("software").value,
            mcVersion: $("version").value.trim() || "1.21.11",
            visibility: "private",
            maxPlayers: 20
          }, true);
          $("createStatus").textContent = "Provisioning. Refresh until the join IP appears, then Add Server in Minecraft.";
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
          if (act === "restart") await api("POST", "/v1/cloud/servers/" + id + "/restart", {}, true);
          if (act === "copy") {
            if (btn.getAttribute("data-host")) await navigator.clipboard.writeText(btn.getAttribute("data-host"));
            return;
          }
          if (act === "delete") await api("DELETE", "/v1/cloud/servers/" + id, null, true);
          if (act === "manage") return openManage(id, btn.getAttribute("data-name") || "server", btn.getAttribute("data-host") || "", btn.getAttribute("data-code") || "");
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
          setTimeout(loadConsole, 400);
        } catch (e) {
          $("consoleOut").textContent = e.message;
        }
      };
      $("consoleIn").addEventListener("keydown", function (event) {
        if (event.key === "Enter") $("sendBtn").click();
      });
      document.querySelector(".tabs").onclick = async function (event) {
        var btn = event.target.closest("button");
        if (!btn) return;
        var tab = btn.getAttribute("data-tab");
        showTab(tab);
        try {
          if (tab === "files") await loadFiles();
          if (tab === "settings") await loadSettings();
          if (tab === "players") await loadPlayers();
          if (tab === "backups") await loadBackups();
        } catch (e) {
          alert(e.message);
        }
      };
      $("fileList").onclick = async function (event) {
        var btn = event.target.closest("button");
        if (!btn) return;
        try {
          if (btn.getAttribute("data-open")) {
            fileDir = btn.getAttribute("data-open");
            await loadFiles();
          }
          if (btn.getAttribute("data-edit")) {
            filePath = btn.getAttribute("data-edit");
            var data = await api("GET", "/v1/cloud/servers/" + activeId + "/files/content?path=" + encodeURIComponent(filePath), null, true);
            $("fileName").textContent = filePath;
            $("fileEditor").value = data.content || "";
          }
          if (btn.getAttribute("data-del")) {
            await api("DELETE", "/v1/cloud/servers/" + activeId + "/files?path=" + encodeURIComponent(btn.getAttribute("data-del")), null, true);
            await loadFiles();
          }
        } catch (e) {
          $("fileStatus").textContent = e.message;
        }
      };
      $("fileUp").onclick = async function () {
        if (fileDir === "." || !fileDir) return;
        var parts = fileDir.split("/");
        parts.pop();
        fileDir = parts.join("/") || ".";
        await loadFiles();
      };
      $("fileReload").onclick = loadFiles;
      $("fileSave").onclick = async function () {
        if (!filePath) return;
        try {
          await api("PUT", "/v1/cloud/servers/" + activeId + "/files/content", { path: filePath, content: $("fileEditor").value }, true);
          $("fileStatus").textContent = "Saved " + filePath;
        } catch (e) {
          $("fileStatus").textContent = e.message;
        }
      };
      $("saveProps").onclick = async function () {
        try {
          await api("PUT", "/v1/cloud/servers/" + activeId + "/properties", { properties: {
            motd: $("propMotd").value,
            difficulty: $("propDifficulty").value,
            gamemode: $("propGamemode").value,
            "max-players": String($("propMax").value || 20),
            "view-distance": String($("propView").value || 8),
            "white-list": $("propWhite").value
          } }, true);
          $("propStatus").textContent = "Saved. Restart the server for every setting to apply.";
        } catch (e) {
          $("propStatus").textContent = e.message;
        }
      };
      $("refreshPlayers").onclick = loadPlayers;
      $("makeBackup").onclick = async function () {
        $("backupStatus").textContent = "Creating backup...";
        try {
          await api("POST", "/v1/cloud/servers/" + activeId + "/backups", {}, true);
          $("backupStatus").textContent = "Backup ready.";
          await loadBackups();
        } catch (e) {
          $("backupStatus").textContent = e.message;
        }
      };
      $("refreshBackups").onclick = loadBackups;
      $("backupList").onclick = async function (event) {
        var btn = event.target.closest("button");
        if (!btn || !btn.getAttribute("data-dl")) return;
        try {
          var res = await fetch(endpoint("/v1/cloud/servers/" + activeId + "/backups/" + btn.getAttribute("data-dl")), {
            headers: { Authorization: "Bearer " + token }
          });
          if (!res.ok) throw new Error("Download failed");
          var blob = await res.blob();
          var url = URL.createObjectURL(blob);
          var a = document.createElement("a");
          a.href = url;
          a.download = "world-backup.tgz";
          a.click();
          URL.revokeObjectURL(url);
        } catch (e) {
          $("backupStatus").textContent = e.message;
        }
      };
      (async function boot() {
        try {
          var info = await fetch("/v1/public/origin").then(function (res) { return res.json(); });
          if (info && info.origin) remote = String(info.origin).replace(/\/$/, "");
        } catch (e) {}
        if (token) {
          api("GET", "/v1/me", null, true).then(function (user) {
            setSession({ token: token, user: user });
          }).catch(function () { setSession(null); });
        }
      })();
    </script>
  </body>
</html>`;
