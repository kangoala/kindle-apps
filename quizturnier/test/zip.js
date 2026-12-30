// Prüft ZIP-Dateien mit Bildern: vom Mac/Linux, von Windows (DOS-Umlaute), mit Fragenliste, kaputt. Aufruf: node test/zip.js
const { chromium } = require('playwright');
const { spawn, execFileSync } = require('child_process');
const fs = require('fs'), path = require('path'), os = require('os');
const PORT = '9955', url = 'http://127.0.0.1:' + PORT, must = (b, t) => { if (!b) throw new Error('FEHLER: ' + t); };
(async () => {
  const d = fs.mkdtempSync(path.join(os.tmpdir(), 'quizzip')), fehler = [];
  const s = spawn('java', ['-Djava.awt.headless=true', '-jar', path.join(__dirname, '../build/quizturnier.jar')], { env: { ...process.env, PORT, LEHRER_PASSWORT: 'geheim', QUIZ_ORDNER: d } });
  const br = await chromium.launch();
  try {
    for (;;) { try { await fetch(url + '/api/ping'); break; } catch (e) { await new Promise(r => setTimeout(r, 100)); } }
    const m = await br.newPage({ viewport: { width: 300, height: 200 } });
    for (const [n, f] of [['a', 'red'], ['b', 'blue'], ['c', 'green'], ['x', 'gray']]) { await m.setContent(`<body style="background:${f}">${n}`); await m.screenshot({ path: `${d}/${n}.png` }); }
    fs.writeFileSync(d + '/z.py', `
import zipfile,sys
d=sys.argv[1]
def r(n): return open(d+'/'+n,'rb').read()
q='Thema: Zip\\nWelche Farbe? [bild:Fräse groß.png] | Rot | Grün | Blau | Gelb\\nWo ist Blau? | [bild:b.png] | [bild:Größe.PNG] | Holz | Stein\\n'
with zipfile.ZipFile(d+'/alles.zip','w',zipfile.ZIP_DEFLATED) as z:
    z.writestr('Quiz/fragen.txt',q.encode('cp1252')); z.writestr('Quiz/Bilder/Fr\\u0061\\u0308se groß.png',r('a.png')); z.writestr('Quiz/Bilder/b.png',r('b.png')); z.writestr('Quiz/Bilder/größe.png',r('c.png'))
    z.writestr('__MACOSX/Quiz/._b.png',b'xx'); z.writestr('Quiz/unbenutzt.png',r('x.png'))
# Windows: Dateinamen als CP850 ohne UTF-8-Kennzeichen
class I(zipfile.ZipInfo):
    def _encodeFilenameFlags(self): return self.filename.encode('cp850'),0
with zipfile.ZipFile(d+'/windows.zip','w') as z:
    for n,f in (('Fräse groß.png','a.png'),('b.png','b.png'),('Größe.png','c.png')): z.writestr(I(n),r(f))
open(d+'/kaputt.zip','wb').write(b'PK kaputt'*50)
open(d+'/frage.txt','w',encoding='utf8').write(q)
`);
    execFileSync('python3', [d + '/z.py', d]);
    const L = await br.newPage(); L.on('pageerror', e => fehler.push(String(e)));
    await L.goto(url + '/lehrer'); await L.fill('#pin', 'geheim'); await L.click('text=Anmelden'); await L.click('text=Fragen bearbeiten');
    const zahl = () => fs.readdirSync(d + '/bilder').length;
    await L.setInputFiles('#eb', d + '/windows.zip'); await L.waitForSelector('text=zuerst die Fragen');
    await L.setInputFiles('#ed', d + '/kaputt.zip'); await L.waitForSelector('text=beschädigt');
    // Alles in einer ZIP-Datei; nur benutzte Bilder werden geladen
    await L.setInputFiles('#eb', d + '/alles.zip'); await L.waitForSelector('text=2 Fragen erkannt');
    must(await L.locator('text=fehlt noch').count() === 0, 'Bild fehlt'); must(zahl() === 3, 'Bilder: ' + zahl());
    // Text und Windows-ZIP getrennt
    await L.fill('#et', fs.readFileSync(d + '/frage.txt', 'utf8')); await L.click('text=Prüfen'); await L.waitForSelector('text=2 Stellen');
    await L.setInputFiles('#eb', d + '/windows.zip'); await L.waitForSelector('text=2 Fragen erkannt');
    must(await L.locator('text=fehlt noch').count() === 0, 'Windows-Umlaute');
    await L.click('text=Alle vorhandenen ersetzen'); await L.click('text=Alte Fragen löschen'); await L.waitForSelector('text=Zip (2)');
    await L.click('text=Zip (2)'); await L.waitForTimeout(500);
    must(await L.$$eval('.klein', l => l.length === 3 && l.every(x => x.naturalWidth === 300)), 'Vorschau');
    must(!fehler.length, fehler.join('\n'));
    console.log('ZIP-Dateien in Ordnung.');
  } catch (e) { console.log(e, fehler); process.exitCode = 1; } finally { await br.close(); s.kill(); }
})();
