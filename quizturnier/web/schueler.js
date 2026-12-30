/* Seite der Schüler: beitreten, Fragen beantworten, Ergebnis sehen. */
(function () {
  var inhalt = $('inhalt'), leiste = $('namen');
  var ich = [];            // Spieler an diesem Gerät: [{t, name}]
  var gewaehlt = 0;        // welcher Name gerade angezeigt wird
  var sichten = [];        // letzte Antwort des Raums je Spieler
  var sperre = 0;          // solange läuft die Rückmeldung zur letzten Frage
  var frage = null;        // {idx, t, seit, ende, limit}
  var timer, laeuft = false, dazu = false, gezeigt = '', wach = null, baumZeit = 0, baum = null;
  var blatt = null;        // geöffneter Rückblick: {art: 'runde' | 'fragen', i, t, d (Daten), zurueck}

  try { ich = JSON.parse(speicher.get('ich') || '[]'); } catch (e) { ich = []; }
  var geraet = speicher.get('geraet');
  if (!geraet) {
    geraet = String(Math.random()).slice(2) + Date.now();
    speicher.set('geraet', geraet);
  }
  function merken() { speicher.set('ich', JSON.stringify(ich)); }
  function wachHalten() {
    try {
      wach = wach || new NoSleep();
      var p = wach.enable();
      if (p && p.catch) p.catch(function () {});
    } catch (e) { /* dann eben nicht */ }
  }

  // ---------- Beitreten
  var vergebens = null; // Raum-Code, der nicht stimmte
  function beitreten(hinweis) {
    frage = null;
    gezeigt = 'beitritt';
    fill(leiste);
    var c = (location.hash.match(/\d{4}/) || [''])[0];
    if (c && c !== vergebens) return eintritt(c, hinweis);
    var code = el('input', { id: 'code', value: c, inputMode: 'numeric', autocomplete: 'off', maxLength: 4, placeholder: 'z. B. 4711' });
    var fehler = el('p', { role: 'alert' }, c ? 'Der Raum-Code ' + c + ' stimmt nicht mehr.' : '');
    var los = el('button.main', { type: 'submit' }, 'Weiter');
    var f = el('form', {}, el('h1', {}, dazu ? 'Weiterer Spieler an diesem Gerät' : 'Quiz-Turnier'), hinweis ? el('p.gold', {}, hinweis) : null,
      el('label', { htmlFor: 'code' }, 'Raum-Code'), code, fehler, los, zurueck());
    f.addEventListener('submit', function (e) {
      e.preventDefault();
      vergebens = null;
      if (!/^\d{4}$/.test(code.value.trim())) { fehler.textContent = 'Der Raum-Code hat vier Ziffern.'; return; }
      location.hash = code.value.trim();
      beitreten(hinweis);
    });
    fill(inhalt, f);
  }
  function zurueck() {
    return dazu ? el('button', { type: 'button', style: 'width:100%;margin-top:10px', on: function () { dazu = false; gezeigt = ''; schleife(); } }, 'Zurück') : null;
  }
  function anmelden(c, name, fehler, danach) {
    wachHalten();
    api('POST', 'join', { c: c, name: name, device: geraet }).then(function (r) {
      ich.push({ t: r.t, name: r.name });
      gewaehlt = ich.length - 1;
      sichten = [];
      merken();
      dazu = false;
      gezeigt = '';
      schleife();
    }, function (e) { fehler.textContent = e.message; danach(e); });
  }
  /** Code stimmt: Name eintippen oder aus der Liste des Lehrers wählen. */
  function eintritt(c, hinweis) {
    api('GET', 'raum', { c: c }).then(function (r) {
      offline(false);
      if (gezeigt !== 'beitritt') return;
      if (r.listOnly) return namenswahl(c, r, hinweis);
      var name = el('input', { id: 'name', autocomplete: 'off', maxLength: 18, placeholder: 'Vorname oder Spitzname' });
      var fehler = el('p', { role: 'alert' }), los = el('button.main', { type: 'submit' }, 'Mitspielen');
      var f = el('form', {}, titel(), hinweis ? el('p.gold', {}, hinweis) : null, el('label', { htmlFor: 'name' }, 'Dein Name'), name, fehler, los, zurueck(), andererRaum(c));
      f.addEventListener('submit', function (e) {
        e.preventDefault();
        los.disabled = true;
        anmelden(c, name.value, fehler, function (e2) { los.disabled = false; if (/aus der Liste/.test(e2.message)) eintritt(c, hinweis); });
      });
      fill(inhalt, f);
    }, function (e) {
      if (gezeigt !== 'beitritt') return;
      if (e.status) { vergebens = c; return beitreten(hinweis); }
      offline(true);
      setTimeout(function () { if (gezeigt === 'beitritt') beitreten(hinweis); }, 1500);
    });
  }
  function titel() { return el('h1', {}, dazu ? 'Weiterer Spieler an diesem Gerät' : 'Quiz-Turnier'); }
  function andererRaum(c) {
    return el('p.center.small.soft', { style: 'margin-top:20px' }, 'Raum ' + c + ' ', el('button.mini', { type: 'button', on: function () { vergebens = null; location.hash = ''; beitreten(); } }, 'Anderer Raum'));
  }
  function namenswahl(c, r, hinweis) {
    var wahl = null, fehler = el('p', { role: 'alert' }), such = el('input', { id: 'suche', placeholder: 'Suchen', autocomplete: 'off', 'aria-label': 'Namen suchen' });
    var liste = el('div'), los = el('button.main.hidden', { type: 'button', style: 'position:sticky;bottom:12px;margin-top:14px;box-shadow:0 4px 18px #000a' });
    function zeichne() {
      var gruppen = {}, s = such.value.trim().toLowerCase();
      r.names.forEach(function (n) { if (n.name.toLowerCase().indexOf(s) >= 0) (gruppen[n.list] = gruppen[n.list] || []).push(n); });
      fill(liste, Object.keys(gruppen).map(function (g) {
        return [el('h3', { style: 'margin-top:16px' }, g), el('div.wahl', {}, gruppen[g].map(function (n) {
          return el('button' + (wahl === n ? '.an' : ''), { type: 'button', disabled: n.s === 'da', lang: 'de', on: function () {
            wahl = n;
            los.disabled = false;
            los.className = 'main';
            los.textContent = n.s === 'weg' ? n.name + ': Das war schon ich' : 'Mitspielen als ' + n.name;
            zeichne();
          } }, wappen(n.w), el('span', {}, n.name, n.s === 'weg' ? el('span.small', {}, ' (Verbindung weg)') : null));
        }))];
      }));
    }
    such.addEventListener('input', zeichne);
    los.addEventListener('click', function () {
      los.disabled = true;
      anmelden(c, wahl.name, fehler, function () { // inzwischen vergeben: Liste neu holen
        api('GET', 'raum', { c: c }).then(function (neu) { r = neu; wahl = null; los.className = 'main hidden'; zeichne(); }, function () { beitreten(); });
      });
    });
    zeichne();
    fill(inhalt, titel(), hinweis ? el('p.gold', {}, hinweis) : null, el('p', {}, 'Wähle deinen Namen:'), r.names.length > 12 ? such : null, liste, fehler, los, zurueck(), andererRaum(c));
  }

  // ---------- Takt
  function plane(ms) {
    clearTimeout(timer);
    timer = setTimeout(schleife, ms);
  }
  function aktiv(v) { return v && /^(question|countdown|soon|load)$/.test(v.view); }

  function schleife() {
    clearTimeout(timer);
    if (!ich.length || dazu) { if (gezeigt !== 'beitritt') beitreten(); if (!ich.length) return; }
    if (laeuft) return plane(200);
    var rest = sperre - Date.now();
    if (rest > 0) return plane(rest);
    laeuft = true;
    // Wer gerade Fragen beantwortet, wird allein abgefragt; die anderen am Gerät gelten als anwesend.
    var dran = -1;
    sichten.forEach(function (v, i) { if (dran < 0 && aktiv(v)) dran = i; });
    var wen = dran >= 0 ? [dran] : ich.map(function (_, i) { return i; });
    Promise.all(wen.map(function (i) {
      var also = ich.filter(function (_, j) { return j !== i; }).map(function (p) { return p.t; }).join(',');
      return api('GET', 'view', { t: ich[i].t, also: also, loaded: geladen[ich[i].t] === undefined ? -1 : geladen[ich[i].t] }).then(function (v) { sichten[i] = v; ladeBilder(ich[i], v); });
    })).then(function () {
      laeuft = false;
      offline(false);
      for (var i = ich.length - 1; i >= 0; i--) {
        if (sichten[i] && sichten[i].view === 'gone') {
          ich.splice(i, 1);
          sichten.splice(i, 1);
          gewaehlt = 0;
          merken();
          if (!ich.length) { dazu = false; return beitreten('Du bist nicht mehr im Raum. Du kannst neu beitreten.'); }
        }
      }
      if (sperre > Date.now()) return plane(sperre - Date.now());
      if (!dazu) zeige();
      var v = sichten[gewaehlt] || {};
      plane(v.view === 'question' ? 1500 : v.view === 'countdown' || v.view === 'soon' ? Math.max(60, Math.min(1000, v.startIn)) : v.view === 'load' ? 250 : 1000);
    }, function () {
      laeuft = false;
      offline(true);
      plane(1500);
    });
  }
  /** Lädt die Bilder der nächsten Frage vorab und meldet danach, dass sie da sind. */
  var geladen = {}, laedt = {}, vorrat = [];
  function ladeBilder(p, v) {
    if (v.view === 'question' || !v.load) { if (v.view !== 'question') { delete geladen[p.t]; delete laedt[p.t]; } return; }
    var name = v.load.idx + ':' + v.load.images.join();
    if (laedt[p.t] === name) return;
    laedt[p.t] = name;
    delete geladen[p.t];
    var offen = v.load.images.length, zu = false;
    function fertig() {
      if (zu || laedt[p.t] !== name) return;
      zu = true;
      geladen[p.t] = v.load.idx;
    }
    vorrat = v.load.images.map(function (id) {
      var b = new Image();
      b.onload = b.onerror = function () { if (--offen === 0) fertig(); };
      b.src = '/bild/' + id;
      return b;
    });
    setTimeout(fertig, 10000);
  }
  document.addEventListener('visibilitychange', function () { if (!document.hidden && ich.length) schleife(); });

  // ---------- Anzeige
  function zeige() {
    for (var i = 0; i < ich.length; i++) if (aktiv(sichten[i])) { gewaehlt = i; break; }
    var bereit = ich.filter(function (_, j) { return sichten[j] && sichten[j].view === 'ready'; });
    if (!aktiv(sichten[gewaehlt]) && bereit.length) return zeigeBereit(bereit);
    var v = sichten[gewaehlt];
    if (!v) return;
    kopf(!aktiv(v));
    if (blatt && (v.view !== 'between' || blatt.t !== ich[gewaehlt].t)) { // das nächste Duell geht vor
      blatt = null;
      gezeigt = '';
    }
    if (v.view === 'question') return zeigeFrage(v);
    frage = null;
    // Nur neu zeichnen, wenn sich etwas geändert hat, damit Knöpfe beim Antippen nicht verschwinden.
    var neu = JSON.stringify([gewaehlt, v, baum]);
    if (blatt) {
      if (blatt.art === 'runde' && (blatt.stand !== v.played + v.state || blatt.d && blatt.d.live && Date.now() - blatt.zeit > 4000)) holeBlatt();
      return;
    }
    if (v.view === 'between' && Date.now() - baumZeit > 4000) holeBaum();
    if (neu === gezeigt || gedrueckt) return;
    gezeigt = neu;
    if (v.view === 'load') fill(inhalt, el('h1.center', {}, 'Bild wird geladen …'));
    else if (v.view === 'lobby') lobby(v);
    else if (v.view === 'countdown') countdown(v);
    else if (v.view === 'wait') warten(v);
    else if (v.view === 'between') zwischen(v);
  }
  function holeBaum() {
    baumZeit = Date.now();
    api('GET', 'board', { t: ich[gewaehlt].t }).then(function (b) { delete b.startIn; delete b.autoIn; baum = b; }, function () {});
  }

  // ---------- Rückblick: Ergebnisse früherer Runden, eigene Fragen und Antworten
  function oeffne(art, i, zurueckZu) {
    blatt = { art: art, i: i, t: ich[gewaehlt].t, zurueck: zurueckZu };
    holeBlatt(true);
  }
  function schliesse() {
    blatt = blatt && blatt.zurueck || null;
    gezeigt = '';
    if (blatt) zeigeBlatt();
    else zeige();
    window.scrollTo(0, 0);
  }
  function holeBlatt(neu) {
    var b = blatt, v = sichten[gewaehlt];
    b.zeit = Date.now();
    b.stand = v.played + v.state;
    api('GET', b.art === 'runde' ? 'runde' : 'rueckblick', { t: b.t, i: b.i }).then(function (d) {
      if (blatt !== b) return;
      var gleich = JSON.stringify(b.d) === JSON.stringify(d);
      b.d = d;
      b.i = d.i;
      if (gleich) return;
      (function male() {
        if (blatt !== b) return;
        if (gedrueckt) return setTimeout(male, 60);
        gezeigt = 'blatt';
        zeigeBlatt();
        if (neu) window.scrollTo(0, 0);
      })();
    }, function (e) {
      if (!neu || blatt !== b) return;
      melde(e.message);
      schliesse();
    });
  }
  function zeigeBlatt() {
    var zu = function () { return el('button.voll', { type: 'button', on: schliesse }, 'Zurück'); };
    fill(inhalt, el('div', { id: 'blatt' }, zu(), blatt.art === 'runde' ? rundenBlatt(blatt.d) : fragenBlatt(blatt.d), zu()));
    var an = inhalt.querySelector('.tage .main');
    if (an) an.parentNode.scrollLeft = an.offsetLeft - an.parentNode.clientWidth / 2;
  }
  function rundenBlatt(d) {
    return el('div', { style: 'margin-top:16px' }, d.names.length > 1 ? el('div.tage', {}, d.names.map(function (n, i) {
      return el('button.mini' + (i === d.i ? '.main' : ''), { type: 'button', style: 'width:auto;margin:0;font-size:1rem', 'aria-label': n, on: function () { blatt.i = i; holeBlatt(); } }, n.replace('Spieltag ', ''));
    })) : null, runde(d.round, d.live, sichten[gewaehlt].name),
    d.mine ? el('button.voll', { type: 'button', on: function () { oeffne('fragen', d.i, blatt); } }, 'Meine Fragen und Antworten') : null);
  }
  function fragenBlatt(d) {
    return el('div', { style: 'margin-top:16px' }, el('h2.center', {}, d.round + ' gegen ' + d.opp), el('p.center', {}, 'Du hattest ' + d.me.right + ' von ' + d.me.n + ' richtig, ' + d.opp + ' ' + d.them.right + '.'),
      d.qs.map(function (q, i) {
        var f = zerlege(q.text);
        return el('div.panel', {}, el('div.row.small', {}, el('span.soft.grow', {}, 'Frage ' + (i + 1) + ' · ' + q.topic),
          el('b' + (q.choice === q.right ? '.gold' : ''), {}, q.choice === q.right ? '✓ Richtig' : q.choice < 0 ? 'Nicht beantwortet' : '✗ Falsch')),
        f.text ? el('div', { lang: 'de', style: 'font-weight:700;margin:.4em 0;overflow-wrap:anywhere' }, f.text) : null, f.bild ? bildEl(f.bild, '.rueckbild', 'Bild zur Frage') : null,
        el('ul.rueck', {}, q.a.map(function (roh, k) {
          var a = zerlege(roh);
          return el('li' + (k === q.right ? '.r' : k === q.choice ? '.f' : ''), {}, el('b', {}, 'ABCD'[k]), el('span', {}, a.bild ? bildEl(a.bild, '', 'Antwort ' + 'ABCD'[k]) : null, a.text),
            k === q.choice ? el('em', {}, 'Deine Antwort') : k === q.right ? el('em', {}, 'Richtig') : null);
        })));
      }));
  }

  function kopf(frei) {
    var s = ich.length > 1 && frei ? ich.map(function (p, i) { return p.name + (i === gewaehlt); }).join() : '';
    if (leiste.getAttribute('data-s') === s) return;
    leiste.setAttribute('data-s', s);
    fill(leiste, s ? ich.map(function (p, i) {
      return el('button.mini' + (i === gewaehlt ? '.main' : ''), { style: 'width:auto;margin:0;font-size:1rem', on: function () { gewaehlt = i; gezeigt = ''; zeige(); } }, p.name);
    }) : null);
  }

  function lobby(v) {
    fill(inhalt, el('div.center', {}, el('p.soft', {}, 'Du bist im Raum als'), el('div.big.gold', { style: 'font-size:2.4rem;overflow-wrap:anywhere' }, wappen(v.w), ' ', v.name),
      el('p', {}, v.players === 1 ? 'Du bist als Erstes da.' : v.players + ' Spieler sind im Raum.'),
      el('p.soft', {}, 'Lass das Handy an und diese Seite offen. Gleich geht es los.')),
      el('div.row', { style: 'justify-content:center;margin-top:26px' },
        ich.length < 4 ? el('button.mini', { on: function () { dazu = true; gezeigt = ''; beitreten(); } }, 'Weiterer Spieler an diesem Gerät') : null,
        raus()));
  }
  function raus() {
    var b = el('button.mini', {
      on: function () {
        if (!b.sicher) { b.sicher = true; b.textContent = 'Wirklich verlassen?'; return; }
        api('POST', 'leave', { t: ich[gewaehlt].t }).then(schleife, function (e) { melde(e.message); });
      }
    }, 'Raum verlassen');
    return b;
  }

  function countdown(v) {
    var s = Math.max(1, Math.ceil(v.startIn / 1000));
    fill(inhalt, el('div.center', {}, el('h1', {}, v.isPractice ? 'Übungsrunde' : v.round),
      v.isPractice ? null : el('p', {}, v.name + ' gegen'), v.isPractice ? null : el('div.gold', { style: 'font-size:2rem;font-weight:800;overflow-wrap:anywhere' }, wappen(v.opp.w), ' ', v.opp.name),
      el('div.big', { style: 'margin-top:20px' }, s)));
    if (navigator.vibrate && s === 3) navigator.vibrate(150);
  }

  function zeigeBereit(l) {
    var s = 'bereit' + l.map(function (p) { return p.t; }).join();
    kopf(false);
    if (gezeigt === s) return;
    gezeigt = s;
    frage = null;
    fill(inhalt, el('div.center', {}, el('h1', {}, 'Wer spielt jetzt?'), el('p.soft', {}, 'Ihr spielt nacheinander an diesem Gerät. Die Zeit läuft erst nach dem Antippen. Die anderen schauen bitte weg.')),
      l.map(function (p) {
        return el('button.main', {
          on: function () {
            wachHalten();
            gewaehlt = ich.indexOf(p);
            api('POST', 'ready', { t: p.t }).then(schleife, function (e) { melde(e.message); });
          }
        }, p.name + ' ist bereit');
      }));
  }

  function punkte(s, jetzt) {
    return el('div.punkte', {}, s.res.map(function (r, i) { return el('i' + (['', '.r', '.f', '.x'][r]) + (i === jetzt ? '.j' : '')); }));
  }

  function zeigeFrage(v) {
    var t = ich[gewaehlt].t, q = v.q;
    if (frage && frage.t === t && frage.idx === q.idx && frage.text === q.text) {
      gegner(v);
      return;
    }
    gezeigt = 'frage';
    frage = { t: t, idx: q.idx, text: q.text, seit: performance.now() - (q.limit - q.left), limit: q.limit, zu: false };
    var f = frage;
    f.balken = el('i');
    f.zeit = el('div.zeit', {}, f.balken);
    f.gegner = el('p.small.soft', { style: 'min-height:1.4em' });
    var frageTeile = zerlege(q.text), bunt = q.a.some(function (a) { return zerlege(a).bild; });
    f.knoepfe = q.a.map(function (roh, i) {
      var a = zerlege(roh);
      return el('button.antwort', { type: 'button', on: function () { antworte(f, i); } }, el('b', {}, 'ABCD'[i]), a.bild ? bildEl(a.bild, '', 'Antwort ' + 'ABCD'[i]) : null, a.text ? el('span', {}, a.text) : null);
    });
    fill(inhalt, el('div.row.small.soft', {}, el('span.grow', {}, (v.isPractice ? 'Übung' : v.round) + ' · Frage ' + (q.idx + 1) + ' von ' + q.n), el('span', {}, q.topic)),
      punkte(v.me, q.idx), f.zeit, frageTeile.text ? el('div.frage', { lang: 'de' }, frageTeile.text) : null,
      frageTeile.bild ? el('button.fragebild', { type: 'button', title: 'Antippen zum Vergrößern', on: function () { gross(frageTeile.bild); } }, bildEl(frageTeile.bild, '', 'Bild zur Frage')) : null,
      el('div.antworten' + (bunt ? '.bilder' : ''), {}, f.knoepfe), f.gegner);
    window.scrollTo(0, 0);
    gegner(v);
    requestAnimationFrame(uhr);
    function uhr() {
      if (frage !== f || f.zu) return;
      var rest = 1 - (performance.now() - f.seit) / f.limit;
      f.balken.style.transform = 'scaleX(' + Math.max(0, rest) + ')';
      if (rest < 0.25) f.zeit.className = 'zeit knapp';
      if (rest <= 0) antworte(f, -1);
      else requestAnimationFrame(uhr);
    }
  }
  function gross(id) {
    var g = el('button', { id: 'gross', type: 'button', title: 'Schließen', on: function () { g.parentNode.removeChild(g); } }, bildEl(id, '', 'Bild zur Frage'));
    document.body.appendChild(g);
  }
  function gegner(v) {
    if (frage && frage.gegner && v.opp) frage.gegner.textContent = v.opp.name + ': ' + v.opp.right + ' richtig nach ' + v.opp.done + ' Fragen';
  }

  function antworte(f, i) {
    if (f.zu) return;
    f.zu = true;
    if ($('gross')) $('gross').click();
    var ms = Math.round(performance.now() - f.seit), versuche = 0;
    f.knoepfe.forEach(function (b, j) { b.disabled = true; if (j === i) b.style.opacity = 1; });
    sperre = Date.now() + 20000;
    (function sende() {
      api('POST', 'answer', { t: f.t, idx: f.idx, choice: i, ms: ms }).then(function (r) {
        offline(false);
        if (!r.ok) { sperre = 0; frage = null; return schleife(); }
        f.knoepfe[r.right].className += ' richtig';
        if (r.choice >= 0 && r.choice !== r.right) f.knoepfe[r.choice].className += ' falsch';
        f.gegner.textContent = r.choice < 0 ? 'Zeit abgelaufen!' : r.choice === r.right ? 'Richtig!' : 'Leider falsch.';
        f.gegner.className = 'center gold';
        f.gegner.style.fontWeight = 700;
        sperre = Date.now() + r.wait;
        plane(r.wait);
      }, function () {
        offline(true);
        if (++versuche < 4) setTimeout(sende, 700);
        else { sperre = 0; frage = null; schleife(); }
      });
    })();
  }

  function duell(meinName, a, andererName, b) {
    return el('div.duell', {}, el('span', {}, meinName, el('div.z', {}, a.right), el('div.small.soft', {}, sek(a.ms))), el('span.soft', {}, ':'),
      el('span', {}, andererName, el('div.z', {}, b.right), el('div.small.soft', {}, sek(b.ms))));
  }

  function warten(v) {
    fill(inhalt, el('div.center', {}, el('h1', {}, 'Fertig!'), el('p', {}, 'Du hast ' + v.me.right + ' von ' + v.me.n + ' richtig, in ' + sek(v.me.ms) + '.')),
      el('div.panel.center', {}, el('p.soft', {}, v.opp.name + ' spielt noch'), el('div.big', { style: 'font-size:2.2rem' }, v.opp.right + ' richtig'), el('p.soft', {}, 'nach ' + v.opp.done + ' von ' + v.opp.n + ' Fragen')));
  }

  function zwischen(v) {
    var l = v.last, teile = [];
    if (v.state === 'FINISHED') {
      teile.push(v.isChampion ? el('div.sieger', {}, el('div.big', {}, '🏆'), el('h1', {}, l && l.liga ? 'Du bist Meister!' : 'Du hast das Turnier gewonnen!')) :
        el('div.sieger', {}, el('p.soft', {}, l && l.liga && !v.outIn ? 'Meister ist' : 'Das Turnier gewinnt'), el('div.big', { style: 'font-size:2.4rem' }, v.champion || 'niemand')));
    } else if (l && l.liga) {
      var frei = l.reason === 'spielfrei';
      teile.push(el('div.center', {}, el('h1' + (l.won || l.draw ? '.gold' : ''), {}, frei ? 'Spielfrei' : l.won ? 'Sieg! 3 Punkte' : l.draw ? 'Unentschieden, 1 Punkt' : 'Niederlage'),
        el('p', {}, frei ? 'An diesem Spieltag hattest du keinen Gegner.' : v.outIn ? 'Für das Finale hat es nicht gereicht.' : !l.me ? 'Dein Gegner ist nicht mehr da.' : '')));
    } else if (l) {
      var titel = !l.me ? 'Du hast ein Freilos.' : l.won ? 'Gewonnen!' : l.open ? 'Knapp daneben' : l.lucky ? 'Verloren, aber du rückst nach!' : 'Ausgeschieden';
      var text = !l.me ? 'Du bist ohne Duell eine Runde weiter.' : l.open ? 'Dieses Duell ist verloren. Die besten Verlierer können aber noch nachrücken.' : l.lucky ? 'Du gehörst zu den besten Verlierern und bist weiter.' :
        l.won ? (l.reason === 'Gegner nicht mehr da' ? 'Dein Gegner ist nicht mehr da.' : 'Du bist eine Runde weiter.') : 'Du kannst weiter üben oder zuschauen.';
      teile.push(el('div.center', {}, el('h1' + (l.won || l.lucky ? '.gold' : ''), {}, titel), el('p', {}, text)));
    } else {
      teile.push(el('div.center', {}, el('h1', {}, 'Das Turnier läuft schon'), el('p', {}, 'Du kannst zuschauen und üben. Beim nächsten Turnier bist du dabei.')));
    }
    if (v.place) teile.push(el('p.center', {}, 'Tabelle: ', el('b.gold', {}, 'Platz ' + v.place.nr + ' von ' + v.place.of), ', ' + v.place.points + (v.place.points === 1 ? ' Punkt' : ' Punkte')));
    if (l && l.me) teile.push(el('div.panel', {}, el('p.small.soft.center', {}, l.round), duell(v.name, l.me, l.opp, l.them),
      el('p.small.soft.center', {}, 'Entscheidend: ' + l.reason),
      el('button.voll', { type: 'button', on: function () { oeffne('fragen', l.i); } }, 'Fragen und Antworten ansehen')));
    if (v.next) teile.push(el('div.panel.center', {}, el('p.soft', {}, 'Als Nächstes: ' + v.next.round), v.next.opp ? el('h2', {}, 'gegen ', wappen(v.next.w), ' ', v.next.opp) : el('h2', {}, v.next.liga ? 'Spielfrei' : 'Freilos')));
    if (v.played > (v.state === 'PAUSE' ? 0 : 1)) teile.push(el('button.voll', { type: 'button', style: 'margin-bottom:10px', on: function () { oeffne('runde', -1); } }, l && l.liga || v.place ? 'Ergebnisse aller Spieltage' : 'Ergebnisse aller Runden'));
    if (v.practiceRun) teile.push(el('p.center', {}, 'Übungsrunde: ' + v.practiceRun.right + ' von ' + v.practiceRun.n + ' richtig'));
    if (v.practiceOk) teile.push(el('button' + (v.in ? '' : '.main'), {
      style: 'width:100%', on: function () { api('POST', 'practise', { t: ich[gewaehlt].t }).then(schleife, function (e) { melde(e.message); }); }
    }, v.practice.total ? 'Weiter üben (' + v.practice.right + ' von ' + v.practice.total + ' richtig)' : 'Übungsrunde außer Konkurrenz'));
    if (baum && baum.rounds.length) {
      var r = baum.rounds[baum.rounds.length - 1];
      teile.push(el('div', { style: 'margin-top:24px' }, runde(r, baum.state === 'ROUND', v.name)));
      if (baum.table.length) teile.push(el('div', { style: 'margin-top:20px' }, tabelle(baum, v.name)));
    }
    fill(inhalt, teile);
  }

  schleife();
})();
