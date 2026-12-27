package com.algebra.lusql.ui;

/** Jedina stranica web konzole; sve je inline, ništa se ne učitava izvana. */
final class ConsolePage {

    private ConsolePage() {
    }

    static final String HTML = """
            <!DOCTYPE html>
            <html lang="hr">
            <head>
            <meta charset="utf-8">
            <title>lusql — web konzola</title>
            <style>
            body { font-family: sans-serif; margin: 1.5rem; }
            textarea { width: 100%; box-sizing: border-box; font-family: monospace; }
            pre { font-family: monospace; white-space: pre-wrap; }
            table { border-collapse: collapse; }
            th, td { border: 1px solid #999; padding: 0.2rem 0.6rem; text-align: left; white-space: pre-wrap; }
            .stmt { background: #f0f0f0; padding: 0.4rem; }
            .null { color: #888; font-style: italic; }
            .error { color: #a00; white-space: pre-wrap; }
            </style>
            </head>
            <body>
            <h1>lusql — web konzola</h1>
            <textarea id="sql" rows="12" spellcheck="false" placeholder="SELECT * FROM t;"></textarea>
            <p>
            <button type="button" id="run">Izvrši</button>
            <button type="button" id="runText">Tekstualni izlaz</button>
            <label>Učitaj skriptu: <input type="file" id="file" accept=".sql,.txt,text/plain"></label>
            </p>
            <p id="status"></p>
            <div id="results"></div>
            <pre id="text"></pre>
            <script>
            "use strict";
            const sql = document.getElementById("sql");
            const statusLine = document.getElementById("status");
            const results = document.getElementById("results");
            const textOutput = document.getElementById("text");
            const fileInput = document.getElementById("file");

            async function send(path, show) {
              statusLine.textContent = "";
              results.textContent = "";
              textOutput.textContent = "";
              try {
                const response = await fetch(path, {
                  method: "POST",
                  headers: { "Content-Type": "text/plain; charset=utf-8" },
                  body: sql.value
                });
                const body = await response.text();
                if (response.status === 200) {
                  show(body);
                } else {
                  statusLine.textContent = "HTTP " + response.status + " " + body;
                }
              } catch (e) {
                statusLine.textContent = "Mrežna greška: " + e.message;
              }
            }

            function run() {
              send("/api/query", body => { results.innerHTML = body; });
            }

            document.getElementById("run").addEventListener("click", run);
            document.getElementById("runText").addEventListener("click", () => {
              send("/api/script", body => { textOutput.textContent = body; });
            });
            sql.addEventListener("keydown", event => {
              if (event.ctrlKey && event.key === "Enter") {
                event.preventDefault();
                run();
              }
            });
            fileInput.addEventListener("change", async () => {
              const file = fileInput.files[0];
              if (!file) {
                return;
              }
              try {
                sql.value = await file.text();
                statusLine.textContent = "";
              } catch (e) {
                statusLine.textContent = "Datoteku nije moguće pročitati: " + e.message;
              }
              fileInput.value = "";
            });
            </script>
            </body>
            </html>
            """;
}
