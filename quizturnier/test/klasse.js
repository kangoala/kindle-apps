// Spielt eine ganze Schulklasse im Browser durch. Aufruf: node test/klasse.js [Bilderordner]
const { chromium, devices } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs'), os = require('os'), path = require('path');
const out = process.argv[2] || 'build/bilder';
const NAMEN = ['Ali', 'Ben', 'Clara', 'David', 'Emma', 'Finn', 'Greta', 'Hanna', 'Ivan', 'Jonas', 'Kim', 'Lena', 'Max', 'Nele', 'Omar', 'Paul', 'Rosa'];
const must = (b, t) => { if (!b) throw new Error('FEHLER: ' + t); };
(async () => {
  fs.mkdirSync(out, { recursive: true });
  const daten = fs.mkdtempSync(path.join(os.tmpdir(), 'quiz'));
  const srv = spawn('java', ['-Djava.awt.headless=true', '-jar', path.join(__dirname, '../build/quizturnier.jar')], { env: { ...process.env, QUIZ_ORDNER: daten } });
  let log = ''; srv.stdout.on('data', d => log += d); srv.stderr.on('data', d => log += d);
  while (!/Port (\d+)/.test(log)) await new Promise(r => setTimeout(r, 100));
  const url = 'http://localhost:' + log.match(/Port (\d+)/)[1], pin = log.match(/PIN (\d+)/)[1];
  const br = await chromium.launch(), fehler = [];
  const seite = async (o) => { const c = await br.newContext(o); const p = await c.newPage(); p.on('pageerror', e => fehler.push(String(e))); p.on('console', m => m.type() === 'error' && !/400|403|Wake Lock/.test(m.text()) && fehler.push(m.text())); return p; };
  try {
    const L = await seite({ viewport: { width: 1180, height: 820 }, deviceScaleFactor: 2 });
    await L.goto(url + '/lehrer');
    await L.fill('#pin', '1'); await L.click('text=Anmelden'); await L.waitForSelector('text=stimmt nicht');
    await L.fill('#pin', pin); await L.click('text=Anmelden'); await L.waitForSelector('.code');
    // Fragen einfügen
    await L.click('text=Fragen bearbeiten');
    await L.fill('#et', 'Thema: Werkstoffe\nWelches Metall ist bei Raumtemperatur flüssig? | Quecksilber | Blei | Zinn | Zink\nWoraus besteht Messing?\na) Kupfer und Zink *\nb) Kupfer und Zinn\nc) Eisen und Zink\nd) Blei und Zinn\n\nKaputt | nur | drei');
    await L.click('text=Prüfen'); await L.waitForSelector('text=2 Fragen erkannt'); await L.waitForSelector('text=Eine Stelle');
    await L.screenshot({ path: out + '/Fragen-einlesen.png', fullPage: true });
    await L.click('text=Zu den vorhandenen dazu'); await L.waitForSelector('text=Werkstoffe (2)');
    await L.fill('#ft', 'Werkstoffe'); await L.fill('#ff', 'Was ist <i>Stahl</i>?');
    for (const [i, w] of ['Eisen mit Kohlenstoff', 'Kupfer', 'Holz', 'Glas'].entries()) await L.fill('#f' + i, w);
    await L.click('button:text-is("Speichern")'); await L.waitForSelector('text=Werkstoffe (3)');
    must(await L.locator('.fragenzeile i').count() === 0, 'Frage als HTML');
    await L.click('button:text-is("Raum")'); await L.waitForSelector('.code');
    await L.selectOption('#n', '3'); await L.waitForTimeout(500);
    const code = await L.textContent('.code');
    const B = await seite({ viewport: { width: 1600, height: 900 } });
    await B.goto(url + '/beamer#' + code);
    const { defaultBrowserType, ...handy } = devices['iPhone 13'];
    const S = [];
    await Promise.all(NAMEN.map(async (n) => {
      const p = await seite(handy); S.push(p);
      await p.goto(url + '/#' + code); await p.fill('#name', n); await p.click('text=Mitspielen'); await p.waitForSelector('text=Du bist im Raum');
    }));
    await S[0].click('text=Weiterer Spieler'); await S[0].fill('#name', 'Sofia'); await S[0].click('text=Mitspielen'); await S[0].waitForSelector('text=Du bist im Raum');
    await L.click('text=+ mittel');
    await L.waitForSelector('text=19 Spieler im Raum');
    await S[1].screenshot({ path: out + '/Handy-Warteraum.png' });
    await L.screenshot({ path: out + '/Lehrer-Raum.png', fullPage: true });
    await B.waitForTimeout(1200); await B.screenshot({ path: out + '/Beamer-Raum.png' });
    await L.click('text=Turnier starten');
    const shots = {}; let raus = false, fertig = false, geuebt = false;
    const spiel = async (p, i) => {
      while (!fertig) {
        if (p.isClosed()) return;
        const b = p.locator('.antwort:enabled');
        const c = await b.count().catch(() => 0);
        if (c === 4) {
          if (!shots.f) { shots.f = 1; await p.screenshot({ path: out + '/Handy-Frage.png' }); }
          await p.waitForTimeout(300 + Math.random() * 900);
          await b.nth(Math.floor(Math.random() * 4)).click({ timeout: 1000 }).catch(() => {});
          if (!shots.r) { shots.r = 1; await p.waitForSelector('.richtig', { timeout: 2000 }).then(() => p.screenshot({ path: out + '/Handy-Aufloesung.png' }), () => {}); }
        } else if (await p.locator('text=ist bereit').count()) await p.locator('text=ist bereit').first().click({ timeout: 1000 }).catch(() => {});
        else if (!shots.a && await p.locator('h1:text-is("Ausgeschieden")').count()) { shots.a = 1; await p.waitForTimeout(1500); await p.screenshot({ path: out + '/Handy-Ausgeschieden.png' }); }
        else if (i % 3 === 0 && await p.locator('h1:text-is("Ausgeschieden")').count()) { geuebt = true; await p.locator('button:has-text("Üb")').first().click({ timeout: 800 }).catch(() => {}); }
        await p.waitForTimeout(150);
      }
    };
    const alle = S.map((p, i) => spiel(p, i).catch(e => { if (!p.isClosed()) throw e; }));
    for (let r = 0; r < 5; r++) {
      if (r === 1 && !raus) { raus = true; await S[5].context().close(); }
      await L.waitForTimeout(9000); await B.screenshot({ path: out + `/Beamer-Runde-${r + 1}.png` });
      if (r === 0) await L.screenshot({ path: out + '/Lehrer-Runde.png', fullPage: true });
      if (r < 4) { await L.locator('button.main:has-text("starten")').click({ timeout: 45000 }); }
    }
    await L.waitForSelector('text=Turniersieg', { timeout: 45000 }); fertig = true;
    await L.waitForTimeout(1500);
    await L.screenshot({ path: out + '/Lehrer-Ende.png', fullPage: true }); await B.screenshot({ path: out + '/Beamer-Ende.png' });
    await Promise.all(alle);
    must(geuebt, 'niemand hat geübt');
    
    await L.click('text=Neues Turnier mit denselben'); await L.waitForSelector('text=Turnier starten');
    must(fehler.length === 0, fehler.slice(0, 5).join('\n'));
    must(!/Exception/.test(log), log);
    must(/Stahl/.test(fs.readFileSync(daten + '/fragen.txt', 'utf8')), 'nicht gespeichert');
    console.log('Klasse mit 19 Spielern durchgespielt, keine Fehler.');
  } catch (e) { console.log(e, fehler.slice(0, 5), log.slice(-1500)); process.exitCode = 1; } finally { await br.close(); srv.kill(); }
})();
