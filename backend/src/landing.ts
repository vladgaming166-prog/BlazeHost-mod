export const LANDING_HTML = `<!doctype html>
<html lang="en">
  <head>
    <meta charset="utf-8"/>
    <meta name="viewport" content="width=device-width, initial-scale=1"/>
    <title>BlazeHost</title>
    <style>
      :root { color-scheme: dark; }
      body { margin:0; min-height:100vh; font-family:Georgia,"Times New Roman",serif; background:#1b1410; color:#f4e6c8; display:grid; place-items:center; }
      main { width:min(520px, calc(100% - 32px)); border:2px solid #8a5a24; background:#2a1d14; padding:28px 24px; }
      h1 { margin:0 0 8px; color:#7cfc7c; }
      p { margin:0 0 12px; line-height:1.45; color:#d7c4a3; }
      .ok { color:#9ae6a0; }
      code { font-family:ui-monospace,Consolas,monospace; color:#ffe08a; }
    </style>
  </head>
  <body>
    <main>
      <h1>BlazeHost</h1>
      <p class="ok">Account server is online.</p>
      <p>Create a BlazeHost username from the in-game Register button. This page is a status check for the Minecraft mod API.</p>
      <p>Health: <code>/health</code></p>
    </main>
  </body>
</html>`;
