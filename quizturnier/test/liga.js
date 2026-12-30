// Prüft Vereinsnamen, Wappen, Themenauswahl bei langsamer Leitung und eine Liga bis zum Finale. Aufruf: node test/liga.js [Bilderordner]
const { chromium, devices } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs'), path = require('path'), os = require('os');
const out = process.argv[2] || 'build/bilder', PORT = '9966', url = 'http://127.0.0.1:' + PORT, must = (b, t) => { if (!b) throw new Error('FEHLER: ' + t); };
const VEREINE = ['FC Schalke 04', 'Borussia Dortmund', 'SC Freiburg', 'Karlsruher SC', 'Hansa Rostock', 'VfB Stuttgart'];
const start = async () => {
  const s = spawn('java', ['-Djava.awt.headless=true', '-jar', path.join(__dirname, '../build/quizturnier.jar')], { env: { ...process.env, PORT, LEHRER_PASSWORT: 'geheim', QUIZ_ORDNER: fs.mkdtempSync(path.join(os.tmpdir(), 'quizliga')) } });
  s.log = ''; s.stderr.on('data', x => s.log += x);
  for (;;) { try { await fetch(url + '/api/ping'); return s; } catch (e) { await new Promise(r => setTimeout(r, 100)); } }
};
(async () => {
  fs.mkdirSync(out, { recursive: true });
  let s = await start(), fertig = false;
  const br = await chromium.launch(), fehler = [];
  const seite = async (o) => { const c = await br.newContext(o), p = await c.newPage(); p.on('pageerror', e => fehler.push(String(e))); return p; };
  try {
    const L = await seite({ viewport: { width: 1180, height: 820 }, deviceScaleFactor: 2 });
    await L.route('**/api/t/**', async r => { await new Promise(x => setTimeout(x, 350)); await r.continue().catch(() => {}); }); // wie über das Internet
    await L.goto(url + '/lehrer'); await L.fill('#pin', 'geheim'); await L.click('text=Anmelden'); await L.waitForSelector('.code');
    // Themen schnell hintereinander umschalten: nichts darf zurückspringen
    const themen = await L.$$eval('[id^="t-"]', l => l.map(x => x.id));
    for (const t of themen) { await L.locator(`label:has([id="${t}"])`).click({ position: { x: 5, y: 5 } }); await L.waitForTimeout(90); }
    await L.locator(`label:has([id="${themen[1]}"])`).click({ delay: 1500 }); // langer Druck über mehrere Aktualisierungen
    await L.waitForTimeout(2500);
    must((await L.$$eval('[id^="t-"]', l => l.map(x => x.checked))).join() === themen.map((_, i) => i === 1).join(), 'Themenauswahl');
    await L.click('text=Alle auswählen');
    await L.click('text=Liga mit Tabelle'); await L.selectOption('#tage', '3'); await L.selectOption('#n', '3');
    await L.click('text=Nur aus einer Liste'); await L.click('text=2. Bundesliga (18)'); await L.click('text=3. Liga (20)');
    await L.waitForSelector('text=56 Namen zur Auswahl');
    const d = fs.mkdtempSync(path.join(os.tmpdir(), 'wappen')), m = await br.newPage({ viewport: { width: 300, height: 300 } });
    await m.setContent('<body style="margin:0;background:transparent"><div style="width:300px;height:300px;border-radius:50%;background:teal">'); await m.screenshot({ path: d + '/sc-freiburg.png', omitBackground: true });
    fs.copyFileSync(d + '/sc-freiburg.png', d + '/Unbekannt.png');
    for (const n of ['DSC-Arminia-Bielefeld', 'TSG-1899-Hoffenheim', 'SV-Muehlenbach']) fs.copyFileSync(d + '/sc-freiburg.png', d + '/' + n + '.png');
    await L.click('summary:has-text("Echte Wappen")'); await L.setInputFiles('#wappendateien', ['sc-freiburg', 'Unbekannt', 'DSC-Arminia-Bielefeld', 'TSG-1899-Hoffenheim', 'SV-Muehlenbach'].map(n => d + '/' + n + '.png'));
    await L.waitForSelector('text=4 Bilder zugeordnet. Kein passender Name: Unbekannt.png');
    // Neustart des Raums: Einstellungen kommen aus dem Browser zurück
    await L.waitForTimeout(1500); s.kill('SIGKILL'); await new Promise(r => s.on('exit', r)); s = await start(); await L.waitForTimeout(4500);
    const st = await (await fetch(url + '/api/raum?c=' + await L.textContent('.code'))).json();
    must(st.listOnly && st.names.length === 56 && st.names.find(n => n.name === 'SC Freiburg').w.i, 'Einstellungen nach Neustart');
    must(st.names.filter(n => n.w.i).map(n => n.name).sort().join() === 'Arminia Bielefeld,SC Freiburg,TSG Hoffenheim', 'Zuordnung der Wappen');
    const code = await L.textContent('.code'), { defaultBrowserType, ...handy } = devices['iPhone 13'], S = [];
    for (const [i, v] of VEREINE.entries()) {
      const p = await seite(handy); S.push(p); await p.goto(url + '/#' + code); await p.waitForSelector('.wahl');
      if (i === 2) { must(await p.locator('.wahl button:disabled').count() === 2, 'vergebene Namen'); await p.screenshot({ path: out + '/Handy-Namenswahl.png' }); }
      await p.locator(`.wahl button:has(span:text-is("${v}"))`).click(); await p.click('text=Mitspielen als'); await p.waitForSelector('text=Du bist im Raum');
    }
    await L.waitForSelector('text=6 Spieler im Raum'); await L.waitForTimeout(800); await L.screenshot({ path: out + '/Lehrer-Liga-Einstellungen.png', fullPage: true });
    const B = await seite({ viewport: { width: 1600, height: 900 } }); await B.goto(url + '/beamer#' + code);
    await L.click('text=Turnier starten');
    const alle = S.map(async (p, i) => {
      while (!fertig) {
        const b = p.locator('.antwort:enabled');
        if (await b.count().catch(() => 0) === 4) { await p.waitForTimeout(200 + Math.random() * 600); await b.nth(Math.random() * 4 | 0).click({ timeout: 800 }).catch(() => {}); }
        await p.waitForTimeout(150);
      }
    });
    for (let r = 0; r < 4; r++) {
      const k = L.locator(`button.main:text-is("${['Spieltag 2', 'Spieltag 3', 'Halbfinale', 'Finale'][r]} starten")`); await k.waitFor({ timeout: 40000 });
      if (r === 1) { await B.waitForTimeout(1300); await B.screenshot({ path: out + '/Beamer-Liga.png' }); await S[0].waitForTimeout(4500); await S[0].screenshot({ path: out + '/Handy-Liga.png', fullPage: true });
        const h = S[0]; // Rückblick: früherer Spieltag, dann eigene Antworten
        await h.click('text=Ergebnisse aller Spieltage'); await h.waitForSelector('#blatt h2:text-is("Spieltag 2")');
        await h.click('.tage button[aria-label="Spieltag 1"]'); await h.waitForSelector('#blatt h2:text-is("Spieltag 1")');
        must(await h.locator('#blatt .paar').count() === 3 && await h.locator('#blatt .paar.mein').count() === 1, 'Spieltag 1'); await h.screenshot({ path: out + '/Handy-Spieltage.png' });
        await h.click('text=Meine Fragen und Antworten'); await h.waitForSelector('.rueck'); must(await h.locator('.rueck').count() === 3 && await h.locator('.rueck li.r').count() === 3, 'Rückblick');
        await h.waitForTimeout(2500); await h.screenshot({ path: out + '/Handy-Rueckblick.png', fullPage: true });
        await h.locator('#blatt button.voll').first().click(); await h.waitForSelector('#blatt h2:text-is("Spieltag 1")'); await h.locator('#blatt button.voll').first().click();
        await h.click('text=Fragen und Antworten ansehen'); await h.waitForSelector('.rueck'); // bleibt offen: das nächste Duell muss trotzdem erscheinen
        await L.screenshot({ path: out + '/Lehrer-Liga.png' }); }
      await k.click();
    }
    await L.waitForSelector('text=Turniersieg', { timeout: 40000 }); fertig = true; await Promise.all(alle);
    await B.waitForTimeout(1300); await B.screenshot({ path: out + '/Beamer-Liga-Ende.png' });
    must(!fehler.length, fehler.join('\n')); must(!/Exception/.test(s.log), s.log);
    console.log('Liga in Ordnung.');
  } catch (e) { fertig = true; console.log(e, fehler, s.log.slice(-800)); process.exitCode = 1; } finally { await br.close(); s.kill(); }
})();
