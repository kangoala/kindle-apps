// Prüft Bilder in Fragen und Antworten samt Sicherung und Neustart. Aufruf: node test/bilder.js [Bilderordner]
const { chromium, devices } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs'), path = require('path'), os = require('os');
const out = process.argv[2] || 'build/bilder', PORT = '9944', url = 'http://127.0.0.1:' + PORT;
const must = (b, t) => { if (!b) throw new Error('FEHLER: ' + t); };
const start = async () => {
  const d = fs.mkdtempSync(path.join(os.tmpdir(), 'quizbild'));
  const s = spawn('java', ['-Djava.awt.headless=true', '-jar', path.join(__dirname, '../build/quizturnier.jar')], { env: { ...process.env, PORT, LEHRER_PASSWORT: 'geheim', QUIZ_ORDNER: d } });
  s.dir = d; s.log = ''; s.stderr.on('data', x => s.log += x);
  for (;;) { try { await fetch(url + '/api/ping'); return s; } catch (e) { await new Promise(r => setTimeout(r, 100)); } }
};
const svg = (inner) => `<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="1000" viewBox="0 0 160 100"><rect width="160" height="100" fill="#fff"/><g fill="none" stroke="#111" stroke-width="2">${inner}</g></svg>`;
const T = {
  schraube: svg('<path d="M20 30h20v40H20zM40 40h90v20H40z"/><path d="M60 40l6 20M70 40l6 20M80 40l6 20M90 40l6 20M100 40l6 20M110 40l6 20"/><path stroke-dasharray="10 3 2 3" stroke-width="1" d="M10 50h135"/>'),
  kreis: svg('<circle cx="80" cy="50" r="34"/>'), dreieck: svg('<path d="M80 14l40 70H40z"/>'), quadrat: svg('<path d="M48 18h64v64H48z"/>'), sechseck: svg('<path d="M60 16h40l20 34-20 34H60L40 50z"/>'),
};
(async () => {
  fs.mkdirSync(out, { recursive: true });
  const br = await chromium.launch(), fehler = [];
  let s = await start();
  try {
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'dateien')), m = await br.newPage({ viewport: { width: 1600, height: 1000 } });
    for (const k in T) { await m.setContent('<body style="margin:0">' + T[k]); await m.screenshot({ path: `${tmp}/${k}.png` }); }
    const seite = async (o) => { const c = await br.newContext(o), p = await c.newPage(); p.on('pageerror', e => fehler.push(String(e))); return p; };
    const anmelden = async (p) => { await p.goto(url + '/lehrer'); await p.fill('#pin', 'geheim'); await p.click('text=Anmelden'); await p.click('text=Fragen bearbeiten'); };
    const L = await seite({ viewport: { width: 1180, height: 820 }, deviceScaleFactor: 2 });
    await anmelden(L);
    // Viele auf einmal, Bilder über Dateinamen
    await L.fill('#et', 'Thema: Formen\nWelche Form hat ein Schraubenkopf M8? | [bild:Sechseck.png] | [bild:kreis.png] | [bild:dreieck.png] | [bild:quadrat.png]\nWas ist hier gezeichnet? [bild:schraube.png] | Schraube | Mutter | Niet | Feder');
    await L.click('text=Prüfen'); await L.waitForSelector('text=fehlt noch');
    await L.setInputFiles('#eb', Object.keys(T).map(k => `${tmp}/${k}.png`));
    await L.waitForSelector('text=2 Fragen erkannt');
    await L.click('text=Alle vorhandenen ersetzen'); await L.click('text=Alte Fragen löschen'); await L.waitForSelector('text=Formen (2)');
    // Einzeln über das Formular, eine Antwort als Bild
    await L.fill('#ft', 'Formen'); await L.fill('#ff', 'Welche Form ist rund?');
    await L.setInputFiles('#f0b', tmp + '/kreis.png'); await L.waitForSelector('#formular .klein');
    for (const i of [1, 2, 3]) await L.fill('#f' + i, ['', 'Würfel', 'Quader', 'Keil'][i]);
    await L.click('button:text-is("Speichern")'); await L.waitForSelector('text=Formen (3)');
    await L.screenshot({ path: out + '/Fragen-mit-Bildern.png', fullPage: true });
    const [dl] = await Promise.all([L.waitForEvent('download'), L.click('text=Fragen als Datei sichern')]);
    await dl.saveAs(tmp + '/sicherung.txt');
    must((fs.readFileSync(tmp + '/sicherung.txt', 'utf8').match(/^#bild /gm) || []).length === 6, 'Sicherung ohne alle Bilder'); // Kreis in zwei Größen
    // Neustart mit leerem Speicher: Fragen und Bilder kommen aus dem Browser zurück
    await L.click('button:text-is("Raum")');
    s.kill('SIGKILL'); await new Promise(r => s.on('exit', r)); s = await start();
    await L.waitForTimeout(4500);
    must(fs.readdirSync(s.dir + '/bilder').length === 6, 'Bilder nach Neustart: ' + fs.readdirSync(s.dir + '/bilder').length);
    await L.waitForSelector('text=Formen (3)'); await L.selectOption('#n', '3');
    const code = await L.textContent('.code'), { defaultBrowserType, ...handy } = devices['iPhone 13'];
    const S = [await seite(handy), await seite(handy)];
    for (const [i, p] of S.entries()) { await p.goto(url + '/#' + code); await p.fill('#name', ['Ali', 'Mia'][i]); await p.click('text=Mitspielen'); await p.waitForSelector('text=Du bist im Raum'); }
    await L.click('text=Turnier starten');
    await Promise.all(S.map(async (p, i) => {
      for (let k = 0; k < 3; k++) {
        await p.waitForSelector('.antwort:enabled', { timeout: 15000 });
        const kaputt = await p.$$eval('#inhalt img', l => l.filter(x => !x.complete || !x.naturalWidth).length);
        must(kaputt === 0, 'Bild war nicht geladen');
        if (!i) {
          await p.screenshot({ path: `${out}/Handy-${await p.locator('.fragebild').count() ? 'Bildfrage' : await p.locator('.bilder .antwort img').count() > 1 ? 'Bildantworten' : 'gemischt'}.png` });
          if (await p.locator('.fragebild').count()) { await p.click('.fragebild'); await p.waitForSelector('#gross img'); await p.click('#gross'); }
        }
        await p.locator('.antwort').nth(k).click(); await p.waitForSelector('.richtig'); await p.waitForTimeout(1300);
      }
    }));
    await L.waitForSelector('text=Turniersieg');
    // Sicherung auf einem frischen Server und in einem anderen Browser einlesen
    s.kill('SIGKILL'); await L.close(); await new Promise(r => setTimeout(r, 300)); s = await start();
    const M = await seite({});
    await anmelden(M); await M.setInputFiles('#ed', tmp + '/sicherung.txt'); await M.waitForSelector('text=3 Fragen erkannt');
    must(fs.readdirSync(s.dir + '/bilder').length === 6, 'Bilder aus der Sicherung');
    must(!fehler.length, fehler.join('\n')); must(!/Exception/.test(s.log), s.log);
    console.log('Bilder in Ordnung.');
  } catch (e) { console.log(e, fehler); process.exitCode = 1; } finally { await br.close(); s.kill(); }
})();
