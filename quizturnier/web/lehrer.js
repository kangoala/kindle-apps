/* Lehreransicht: Raum, Einstellungen, Turnier steuern, Fragen pflegen. */
(function () {
  var seite = $('seite'), key = null, st = null, tab = 'raum', bild = '', timer, adresse = null, geprueft = false;
  var m = location.hash.match(/k=([0-9a-f]{64})/);
  if (m) {
    speicher.set('lehrer', m[1]);
    history.replaceState(null, '', '/lehrer');
  }
  key = m ? m[1] : speicher.get('lehrer');

  function get(p) { return api('GET', 't/' + p, {}, { 'X-Key': key }); }
  function post(p, d) { return api('POST', 't/' + p, d || {}, { 'X-Key': key }); }
  function tu(p, d, ok) {
    return post(p, d).then(function (r) { if (ok) melde(ok); bild = ''; hole(); return r; }, function (e) { melde(e.message); });
  }
  /** Knopf, der vor dem Ausführen einmal nachfragt. */
  function sicher(text, frage, fn, klasse) {
    var b = el('button' + (klasse || ''), {
      on: function () {
        if (b.scharf) { b.scharf = false; b.className = b.className.replace(' armed', ''); b.textContent = text; return fn(); }
        b.scharf = true; b.className += ' armed'; b.textContent = frage;
        setTimeout(function () { if (b.scharf) { b.scharf = false; b.className = b.className.replace(' armed', ''); b.textContent = text; } }, 4000);
      }
    }, text);
    return b;
  }

  function anmelden(text) {
    var p = el('input', { id: 'pin', type: 'password', autocomplete: 'current-password' });
    var fehler = el('p', { role: 'alert' }, text || '');
    var f = el('form.panel', { style: 'max-width:420px;margin:12vh auto 0' }, el('h1', {}, 'Lehreransicht'), el('label', { htmlFor: 'pin' }, 'Lehrer-Passwort oder PIN'), p, fehler,
      el('button.main', { style: 'margin-top:12px' }, 'Anmelden'));
    f.addEventListener('submit', function (e) {
      e.preventDefault();
      api('POST', 't/login', { pin: p.value }).then(function (r) { key = r.k; speicher.set('lehrer', key); bild = ''; hole(); }, function (e2) { fehler.textContent = e2.message; });
    });
    fill(seite, f);
  }

  function hole() {
    clearTimeout(timer);
    var stand = aenderung;
    get('state').then(function (s) {
      offline(false);
      if (st && (sendet || stand !== aenderung)) uebernimmEigene(s); // eigene Änderung ist noch unterwegs
      st = s;
      if (geprueft !== s.epoch) { geprueft = s.epoch; versucht = {}; wiederherstellen(); } // neue Kennung = Server wurde neu gestartet
      nachliefern();
      zeige();
      clearTimeout(timer); // auch bei mehreren Abfragen gleichzeitig läuft nur ein Takt weiter
      timer = setTimeout(hole, 1000);
    }, function (e) {
      if (e.status === 403) { speicher.set('lehrer', null); return anmelden(); }
      offline(true);
      clearTimeout(timer);
      timer = setTimeout(hole, 2000);
    });
  }

  /** Im Internet vergisst der Raum nach einer Pause die Fragen; dieser Browser hebt eine Kopie auf. */
  function wiederherstellen() {
    var k = speicher.get('fragen');
    var e = speicher.get('einstellungen');
    if (!st.adjusted && e && st.state === 'LOBBY') {
      try {
        e = JSON.parse(e);
        FELDER.forEach(function (f) { if (e[f] !== undefined) st[f] = e[f]; });
        ['topics', 'lists'].forEach(function (f) { st[f].forEach(function (t) { t.on = f === 'topics' ? e.off.indexOf(t.name) < 0 : e.lists.indexOf(t.name) >= 0; }); });
        einstellen({});
      } catch (x) { speicher.set('einstellungen', null); }
    }
    if (st.custom || !k) return;
    tu('fragen', { rev: st.rev, text: k }).then(function (r) { if (r) melde(r.count + ' eigene Fragen wiederhergestellt.'); });
  }

  // ---------- Bilder: Kopie in diesem Browser, damit sie nach einer Pause des Raums im Internet nicht fehlen
  var versucht = {}, lade = null;
  function lager() {
    lade = lade || new Promise(function (ok, fail) {
      var r = indexedDB.open('quizturnier', 1);
      r.onupgradeneeded = function () { r.result.createObjectStore('bilder'); };
      r.onsuccess = function () { ok(r.result); };
      r.onerror = fail;
    });
    return lade;
  }
  function imLager(art, id, wert) {
    return lager().then(function (db) {
      return new Promise(function (ok, fail) {
        var s = db.transaction('bilder', art === 'put' ? 'readwrite' : 'readonly').objectStore('bilder'), r = art === 'put' ? s.put(wert, id) : s.get(id);
        r.onsuccess = function () { ok(r.result); };
        r.onerror = fail;
      });
    }).catch(function () { return null; });
  }
  function nachliefern() {
    st.missing.forEach(function (id) {
      if (versucht[id]) return;
      versucht[id] = true;
      imLager('get', id).then(function (d) { if (d) post('bild', { data: d }).catch(function () { delete versucht[id]; }); });
    });
  }
  function hochladen(base64) {
    return post('bild', { data: base64 }).then(function (r) { return imLager('put', r.id, base64).then(function () { return r.id; }); });
  }
  /** Verkleinert ein Foto oder einen Screenshot, damit es auf den Handys schnell da ist. */
  function verkleinern(datei, max, durchsichtig) {
    return new Promise(function (ok, fail) {
      var url = URL.createObjectURL(datei), b = new Image();
      b.onload = function () {
        var f = Math.min(1, max / Math.max(b.naturalWidth, b.naturalHeight)), c = document.createElement('canvas'), g = c.getContext('2d');
        c.width = Math.max(1, Math.round(b.naturalWidth * f));
        c.height = Math.max(1, Math.round(b.naturalHeight * f));
        if (!durchsichtig) {
          g.fillStyle = '#fff';
          g.fillRect(0, 0, c.width, c.height);
        }
        g.imageSmoothingQuality = 'high';
        g.drawImage(b, 0, 0, c.width, c.height);
        URL.revokeObjectURL(url);
        ok((durchsichtig ? c.toDataURL('image/png') : c.toDataURL('image/jpeg', 0.82)).split(',')[1]);
      };
      b.onerror = function () { URL.revokeObjectURL(url); fail({ message: 'Das Bild „' + datei.name + '“ kann der Browser nicht lesen. Bitte JPG oder PNG nehmen.' }); };
      b.src = url;
    });
  }
  function bildSpeichern(datei, max, durchsichtig) { return verkleinern(datei, max || 800, durchsichtig).then(hochladen); }

  function link() {
    var lokal = /^(localhost|127\.)/.test(location.hostname);
    if (!lokal || st.cloud) return location.origin;
    if (st.urls.indexOf(adresse) < 0) adresse = st.urls[0] || null;
    return adresse;
  }

  function zeige() {
    if (tab === 'fragen') return;
    if (!st.sekunden) {
      st.sekunden = true;
      st.startIn = Math.ceil(st.startIn / 1000);
      st.autoIn = st.autoIn < 0 ? -1 : Math.ceil(st.autoIn / 1000);
    }
    var neu = JSON.stringify(st);
    if (neu === bild || gedrueckt) return;
    // Nicht neu zeichnen, während eine Auswahl offen oder ein Knopf scharf ist.
    var a = document.activeElement;
    if (bild && (a && /^(SELECT|TEXTAREA)$/.test(a.tagName) || seite.querySelector('.armed'))) return;
    bild = neu;
    var fokus = a && a.id && seite.contains(a) ? a.id : null;
    var offen = Array.prototype.map.call(seite.querySelectorAll('details[open]'), function (d) { return d.id; });
    fill(seite, kopf(), st.state === 'LOBBY' ? lobby() : turnier());
    offen.forEach(function (id) { if ($(id)) $(id).open = true; });
    if (fokus && $(fokus)) $(fokus).focus({ preventScroll: true });
  }

  function kopf() {
    var a = link();
    return el('div.kopf', {}, el('h1', {}, 'Quiz-Turnier'),
      el('button' + (tab === 'raum' ? '.main' : ''), { on: function () { tab = 'raum'; bild = ''; hole(); } }, 'Raum'),
      el('button' + (tab === 'fragen' ? '.main' : ''), { on: fragen }, 'Fragen bearbeiten'),
      el('a.btn', { href: '/beamer#' + st.code + (a ? ',' + encodeURIComponent(a) : ''), target: '_blank', rel: 'noopener' }, 'Beamer-Ansicht'));
  }

  // ---------- Vor dem Start
  var FELDER = ['n', 'seconds', 'auto', 'practiceOk', 'league', 'finals', 'days', 'listOnly', 'own', 'crests'], aenderung = 0, sendet = false, nochmal = false;
  function namenVon(liste, an) { return liste.filter(function (t) { return t.on === an; }).map(function (t) { return t.name; }); }
  /** Zeigt die Änderung sofort und schickt immer nur den neuesten Stand; so geht auch bei schnellem Antippen nichts verloren. */
  function einstellen(neu) {
    for (var k in neu) st[k] = neu[k];
    aenderung++;
    st.pool = st.topics.reduce(function (z, t) { return z + (t.on ? t.count : 0); }, 0);
    var e = { off: namenVon(st.topics, false), lists: namenVon(st.lists, true) };
    FELDER.forEach(function (f) { e[f] = st[f]; });
    speicher.set('einstellungen', JSON.stringify(e));
    if (document.activeElement && document.activeElement.tagName === 'SELECT') document.activeElement.blur();
    if (tab === 'raum') { gedrueckt = false; bild = ''; zeige(); }
    if (sendet) { nochmal = true; return; }
    sende();
  }
  function sende() {
    sendet = true;
    nochmal = false;
    var c = Object.keys(st.crests).map(function (k) { return k + '=' + st.crests[k]; }).join('\n');
    post('settings', { n: st.n, seconds: st.seconds, auto: st.auto ? 1 : 0, practice: st.practiceOk ? 1 : 0, league: st.league ? 1 : 0, finals: st.finals ? 1 : 0, days: st.days,
      listOnly: st.listOnly ? 1 : 0, own: st.own, crests: c, off: namenVon(st.topics, false).join('\n'), lists: namenVon(st.lists, true).join('\n') }).then(function () {
      if (nochmal) return sende();
      sendet = false;
      hole();
    }, function (e) {
      sendet = false;
      melde(e.message);
      hole();
    });
  }
  function uebernimmEigene(s) {
    FELDER.forEach(function (f) { s[f] = st[f]; });
    ['topics', 'lists'].forEach(function (f) {
      s[f].forEach(function (t) { st[f].forEach(function (a) { if (a.name === t.name) t.on = a.on; }); });
    });
    s.pool = s.topics.reduce(function (z, t) { return z + (t.on ? t.count : 0); }, 0);
  }
  function schalte(art, name, an) {
    st[art].forEach(function (t) { if (t.name === name) t.on = an; });
    if (art === 'lists' && !st.lists.some(function (l) { return l.on && l.count; })) {
      st.lists.forEach(function (l) { if (l.name === name) l.on = !!l.count; });
      if (!st.lists.some(function (l) { return l.on && l.count; })) st.lists[0].on = true;
      melde('Eine Liste muss angehakt bleiben. Hake zuerst eine andere an.');
    }
    einstellen({});
  }
  function alle(an) {
    st.topics.forEach(function (t) { t.on = an; });
    einstellen({});
  }
  function wahl(id, werte, wert, einheit, fn) {
    return el('select', { id: id, onchange: function () { fn(this.value); } }, werte.map(function (w) { return el('option', { value: w, selected: w === wert }, w + einheit); }));
  }
  function haken(text, an, fn, id) {
    return el('label.check' + (an ? '.an' : ''), {}, el('input', { type: 'checkbox', id: id || 'h-' + text, checked: an, onchange: function () { fn(this.checked); } }), el('span', {}, text));
  }
  function umschalter(werte, wert, fn) {
    return el('div.umschalter', {}, werte.map(function (w) { return el('button' + (w[0] === wert ? '.main' : ''), { 'aria-pressed': String(w[0] === wert), on: function () { fn(w[0]); } }, w[1]); }));
  }
  function leute() {
    return el('div.leute', {}, st.players.map(function (p) {
      return el('span' + (p.on ? '' : '.weg'), { title: p.on ? 'verbunden' : 'keine Verbindung' }, wappen(p.w), p.name, sicher('✕', '✕?', function () { tu('kick', { id: p.id }); }));
    }));
  }

  function lobby() {
    var a = link(), n = st.players.length;
    var beitritt = el('div.panel', {}, el('h2', {}, 'So kommen die Schüler in den Raum'),
      a ? el('div.beitritt', {}, qr(a + '/#' + st.code), el('div', {}, el('p.soft', {}, 'QR-Code scannen oder im Browser öffnen'), el('div.adresse', {}, a.replace('http://', '')),
        el('p.soft', {}, 'Raum-Code'), el('div.code', {}, st.code))) : el('p', {}, 'Dieser PC ist mit keinem Netzwerk verbunden. Bitte mit dem Schul-WLAN verbinden.'),
      st.urls.length > 1 && a !== location.origin ? el('div', {}, el('label', { htmlFor: 'adr' }, 'Der PC hat mehrere Adressen. Klappt diese nicht, bitte eine andere wählen:'),
        el('select', { id: 'adr', onchange: function () { adresse = this.value; this.blur(); bild = ''; zeige(); } }, st.urls.map(function (u) { return el('option', { value: u, selected: u === a }, u); }))) : null,
      el('details', { id: 'hilfe' }, el('summary', {}, 'Die Seite öffnet sich auf den Handys nicht?'),
        st.cloud ? el('p', {}, 'Prüfe, ob das Handy überhaupt ins Internet kommt. In manchen Schulnetzen muss man sich zuerst auf einer Startseite anmelden.') :
          [el('p', {}, '1. Handy und PC müssen im selben WLAN sein.'),
            el('p', {}, '2. Die Windows-Firewall muss das Programm erlauben. Beim ersten Start fragt Windows danach, dabei bitte auch öffentliche Netzwerke ankreuzen.'),
            el('p', {}, '3. Viele Schulnetze verbieten, dass sich Geräte untereinander sehen. Dann hilft nur der Raum im Internet oder ein eigener kleiner WLAN-Router.')]));
    var spieler = el('div.panel', {}, el('h2', {}, n === 0 ? 'Noch niemand im Raum' : n === 1 ? '1 Spieler im Raum' : n + ' Spieler im Raum'), leute(),
      el('div.row', { style: 'margin-top:14px' }, el('span.soft', {}, 'Computer-Spieler dazu:'),
        [['leicht', 50], ['mittel', 70], ['schwer', 85]].map(function (x) { return el('button.mini', { on: function () { tu('bot', { skill: x[1] }); } }, '+ ' + x[0]); })));
    var runden = st.league ? ligaplan(n) : plan(n);
    var tage = st.days || (n % 2 ? n : n - 1);
    var regeln = el('div.panel', {}, el('h2', {}, 'Turnier'),
      umschalter([[false, 'K.-o.-Turnier'], [true, 'Liga mit Tabelle']], st.league, function (x) { einstellen({ league: x }); }),
      st.league ? el('div', {}, el('label', { htmlFor: 'tage' }, 'Spieltage'),
        el('select', { id: 'tage', onchange: function () { einstellen({ days: +this.value }); } }, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 17, 20, 34].map(function (w) {
          return el('option', { value: w, selected: w === st.days }, w ? String(w) : 'Jeder gegen jeden' + (n > 1 ? ' (' + (n % 2 ? n : n - 1) + ')' : ''));
        })),
        ende(),
        n > 2 && n % 2 ? el('p.small.gold', {}, 'Ungerade Spielerzahl: An jedem Spieltag hat einer spielfrei und bekommt keine Punkte. Mit einem Computer-Spieler geht es auf.') : null,
        n > 1 && tage > (n % 2 ? n : n - 1) ? el('p.small.gold', {}, 'Bei ' + n + ' Spielern wiederholen sich Paarungen nach ' + (n % 2 ? n : n - 1) + ' Spieltagen.') : null) : null,
      el('div.row', {}, el('div.grow', {}, el('label', { htmlFor: 'n' }, 'Fragen je Duell'), wahl('n', [3, 5, 7, 9, 11, 13, 15], st.n, '', function (w) { einstellen({ n: +w }); })),
        el('div.grow', {}, el('label', { htmlFor: 'sek' }, 'Zeit je Frage'), wahl('sek', [10, 15, 20, 30, 45, 60, 90], st.seconds, ' Sekunden', function (w) { einstellen({ seconds: +w }); }))),
      haken('Nächste Runde startet von selbst', st.auto, function (x) { einstellen({ auto: x }); }),
      haken('Wer gerade nicht spielt, darf Übungsfragen beantworten', st.practiceOk, function (x) { einstellen({ practiceOk: x }); }),
      el('h3', { style: 'margin-top:18px' }, 'Themen'),
      st.topics.length > 2 ? el('div.row', {}, el('button.mini', { on: function () { alle(true); } }, 'Alle auswählen'), el('button.mini', { on: function () { alle(false); } }, 'Alle abwählen')) : null,
      st.topics.length ? st.topics.map(function (t) {
        return haken(t.name + ' (' + t.count + ')', t.on, function (x) { schalte('topics', t.name, x); }, 't-' + t.name);
      }) : el('p', {}, 'Es gibt noch keine Fragen.'),
      el('p.soft.small', {}, st.pool + ' Fragen ausgewählt.' + (n > 1 && st.pool < runden.length * st.n ? ' Für ' + runden.length + ' Runden ohne Wiederholung wären ' + runden.length * st.n + ' gut.' : '')),
      n > 1 ? el('p', {}, 'Ablauf: ' + (st.league ? ligatext(n) : runden.join(', '))) : null,
      el('button.main', { style: 'width:100%;font-size:1.25rem;margin-top:8px', disabled: n < 2, on: function () { schlaf(); tu('start'); } }, n < 2 ? 'Mindestens 2 Spieler nötig' : 'Turnier starten'));
    return el('div.zwei', {}, el('div', {}, beitritt, spieler), el('div', {}, regeln, namensPanel()));
  }
  /** Wie die Liga endet; lässt sich bis zum Schluss des letzten Spieltags umstellen. */
  function ende() {
    return el('div', {}, el('label', {}, 'Nach dem letzten Spieltag'),
      umschalter([[false, 'Tabellenerster ist Meister'], [true, 'Halbfinale und Finale']], st.finals, function (x) { einstellen({ finals: x }); }),
      el('p.small.soft', {}, st.finals ? 'Die besten vier der Tabelle spielen Halbfinale (1. gegen 4., 2. gegen 3.) und Finale.' : 'Die Tabelle entscheidet, es gibt keine weiteren Spiele.'));
  }
  function ligaplan(n) {
    var l = [], t = st.days || (n % 2 ? n : n - 1);
    for (var i = 1; i <= t; i++) l.push('Spieltag ' + i);
    return st.finals ? l.concat(n > 3 ? ['Halbfinale', 'Finale'] : ['Finale']) : l;
  }
  function ligatext(n) {
    var t = st.days || (n % 2 ? n : n - 1);
    return t + (t === 1 ? ' Spieltag' : ' Spieltage') + (st.finals ? n > 3 ? ', Halbfinale, Finale' : ', Finale' : ', dann ist der Tabellenerste Meister');
  }

  // ---------- Namen der Spieler
  function namensPanel() {
    return el('div.panel', { id: 'namenpanel' }, el('h2', {}, 'Namen der Spieler'),
      umschalter([[false, 'Frei eintippen'], [true, 'Nur aus einer Liste']], st.listOnly, function (x) {
        if (x && !st.lists.some(function (l) { return l.on && l.count; })) st.lists[0].on = true;
        einstellen({ listOnly: x });
      }),
      st.listOnly ? el('div', {}, st.lists.map(function (l) { return haken(l.name + ' (' + l.count + ')', l.on, function (x) { schalte('lists', l.name, x); }, 'l-' + l.name); }),
        el('p.small.soft', {}, st.free + ' Namen zur Auswahl. Jeder Name kann nur einmal gewählt werden.'),
        el('details', { id: 'eigene' }, el('summary', {}, 'Eigene Liste schreiben'), eigeneListe()),
        el('details', { id: 'wappen' }, el('summary', {}, 'Echte Wappen oder Bilder hinzufügen' + (Object.keys(st.crests).length ? ' (' + Object.keys(st.crests).length + ')' : '')), wappenWahl())) :
        el('p.small.soft', {}, 'Jeder tippt einen eigenen Namen ein.'));
  }
  function eigeneListe() {
    var t = el('textarea', { id: 'eigenertext', value: st.own, placeholder: 'Team Zahnrad\nTeam Kolben\nTeam Feder', 'aria-label': 'Eigene Namen, einer je Zeile' });
    return [el('p.small.soft', {}, 'Ein Name je Zeile. Wer mag, ergänzt Kürzel und zwei Farben: Team Zahnrad | ZAH | #aa3300 | #ffffff'), t,
      el('button', { style: 'margin-top:8px', on: function () {
        var l = st.lists.filter(function (x) { return x.name === 'Eigene Liste'; })[0], voll = !!t.value.trim();
        if (voll) { l.on = true; l.count = l.count || 1; } else l.on = false;
        t.blur();
        einstellen({ own: t.value });
        melde('Liste gespeichert.');
      } }, 'Liste speichern')];
  }
  function schlicht(s) {
    return (s.normalize ? s.normalize('NFC') : s).toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss').replace(/[^a-z0-9]/g, '');
  }
  /** Name ohne „FC“, „SV“, Jahreszahlen usw.: „DSC-Arminia-Bielefeld“ passt so zu „Arminia Bielefeld“. */
  function kern(s) {
    return s.split(/[^0-9A-Za-zÀ-ÿ\u0300-\u036f]+/).filter(function (w) { return !/^(\d+|[1-9]?fc|sc|sv|bv|fv|tv|sg|tsv|tsg|ssv|fsv|asv|dsc|msv|bsc|ksv|vfb|vfl|vfr|tus|spvgg|ev)$/i.test(w); }).map(schlicht).join('');
  }
  function wappenWahl() {
    var feld = el('input', { type: 'file', id: 'wappendateien', accept: 'image/*,.zip,application/zip', multiple: true });
    feld.addEventListener('change', function () {
      var l = Array.prototype.slice.call(feld.files), neu = {}, daneben = [];
      feld.value = '';
      if (!l.length) return;
      melde('Bilder werden geladen …');
      Promise.all([get('namen'), Promise.all(l.map(function (f) {
        return /\.zip$/i.test(f.name) ? auspacken(f) : [{ namen: [f.name], blob: function () { return f; } }];
      }))]).then(function (r) {
        var namen = {}, kerne = {}, dateien = [].concat.apply([], r[1]);
        r[0].names.forEach(function (n) {
          var s = schlicht(n), c = kern(n);
          if (namen[s]) return;
          namen[s] = true;
          if (c) kerne[c] = kerne[c] ? 'mehrdeutig' : s;
        });
        function ohneEndung(n) { return n.replace(/\.\w+$/, ''); }
        function treffer(d) { return d.namen.map(function (n) { return schlicht(ohneEndung(n)); }).filter(function (n) { return namen[n]; })[0]; }
        var genau = {};
        dateien.forEach(function (d) { var k = treffer(d); if (k) genau[k] = true; });
        return dateien.reduce(function (p, d) {
          var k = treffer(d) || d.namen.map(function (n) { return kerne[kern(ohneEndung(n))]; }).filter(function (n) { return namen[n] && !genau[n]; })[0];
          if (!k) { daneben.push(d.namen[0]); return p; }
          return p.then(function () { return bildSpeichern(d.blob(), 200, true); }).then(function (id) { neu[k] = id; });
        }, Promise.resolve());
      }).then(function () {
        var alle = {}, k;
        for (k in st.crests) alle[k] = st.crests[k];
        for (k in neu) alle[k] = neu[k];
        einstellen({ crests: alle });
        var z = Object.keys(neu).length;
        melde((z === 1 ? 'Ein Bild' : z + ' Bilder') + ' zugeordnet.' + (daneben.length ? ' Kein passender Name: ' + daneben.slice(0, 4).join(', ') + (daneben.length > 4 ? ' und weitere' : '') : ''));
      }).catch(function (e) { melde(e.message || 'Das hat nicht geklappt.'); });
    });
    return [el('p.small.soft', {}, 'Ohne eigene Bilder zeigt das Spiel einfache Schilde in den Vereinsfarben. Für echte Wappen wählst du Bilddateien oder eine ZIP-Datei, die so heißen wie der Name, zum Beispiel „FC Schalke 04.png“.'), feld,
      Object.keys(st.crests).length ? el('div', { style: 'margin-top:8px' }, sicher('Alle Bilder entfernen', 'Wirklich entfernen?', function () { einstellen({ crests: {} }); }, '.mini')) : null];
  }
  function plan(n) {
    var l = [], p = 1;
    while (p * 2 <= n) p *= 2;
    if (p !== n) l.push('Vorrunde');
    for (; p > 1; p /= 2) l.push(rundenName(p / 2));
    return l;
  }
  var wach;
  function schlaf() {
    try { wach = wach || new NoSleep(); var p = wach.enable(); if (p && p.catch) p.catch(function () {}); } catch (e) { /* egal */ }
  }

  // ---------- Während und nach dem Turnier
  function turnier() {
    var r = st.rounds[st.rounds.length - 1], offen = r.matches.filter(function (x) { return !x.decided; }).length, knopf;
    if (st.state === 'ROUND') knopf = el('div.row', {}, el('h2.grow', { style: 'margin:0' }, st.startIn > 0 ? r.name + (r.day ? ' von ' + st.lastDay : '') + ' beginnt in ' + st.startIn : r.name + ': noch ' + offen + (offen === 1 ? ' Duell' : ' Duelle')),
      sicher('Runde jetzt beenden', 'Offene Fragen zählen als falsch. Beenden?', function () { tu('endround'); }));
    else if (st.state === 'PAUSE') knopf = el('div.row', {}, el('h2.grow', { style: 'margin:0' }, 'Runde beendet' + (st.autoIn >= 0 ? ', weiter in ' + st.autoIn + ' s' : '')),
      el('button.main', { style: 'font-size:1.2rem', on: function () { schlaf(); tu('next'); } }, r.name + ' starten'));
    else knopf = el('div.row', { style: 'justify-content:center' }, el('button.main', { on: function () { tu('lobby'); } }, 'Neues Turnier mit denselben Schülern'),
      sicher('Raum leeren und neuen Code', 'Alle Schüler entfernen?', function () { tu('newroom'); }));
    return el('div', {}, el('div.panel', { style: 'margin-bottom:16px' }, st.state === 'FINISHED' ? siegerehrung(st) : null, knopf, r.day && st.state !== 'FINISHED' ? ende() : null), nachruecker(st), turnierbaum(st),
      st.state === 'FINISHED' ? auswertung() : null,
      el('details', { id: 'leute', style: 'margin-top:18px' }, el('summary', {}, 'Teilnehmer (' + st.players.length + '), Raum-Code ' + st.code), leute()),
      el('div.row', { style: 'margin-top:12px' }, haken('Nächste Runde startet von selbst', st.auto, function (x) { einstellen({ auto: x }); }),
        haken('Üben erlaubt', st.practiceOk, function (x) { einstellen({ practiceOk: x }); }),
        st.state !== 'FINISHED' ? sicher('Turnier abbrechen', 'Wirklich abbrechen?', function () { tu('lobby'); }, '.mini') : null));
  }
  function auswertung() {
    if (!st.hard.length) return null;
    return el('div.panel', { style: 'margin-top:16px' }, el('h2', {}, 'Diese Fragen fielen schwer'),
      el('table', {}, el('tr', {}, el('th', {}, 'Frage'), el('th', {}, 'Richtige Antwort'), el('th', {}, 'Richtig')),
        st.hard.map(function (h) { return el('tr', {}, el('td', {}, mitBild(h.text)), el('td', {}, mitBild(h.right)), el('td', {}, h.correct + ' von ' + h.asked)); })));
  }

  // ---------- Fragen
  var bank = null, offenesThema = null;
  function fragen() {
    get('fragen').then(function (b) { tab = 'fragen'; bank = b; fragenSeite(); window.scrollTo(0, 0); }, function (e) { melde(e.message); });
  }
  function sauber(s) { return s.replace(/[|\s]+/g, ' ').trim(); }
  function alsText(liste) {
    var themen = {}, reihe = [];
    liste.forEach(function (q) { if (!themen['#' + q.topic]) { themen['#' + q.topic] = []; reihe.push(q.topic); } themen['#' + q.topic].push([q.text, q.right].concat(q.wrong).map(sauber).join(' | ')); });
    return reihe.map(function (t) { return 'Thema: ' + t + '\n' + themen['#' + t].join('\n'); }).join('\n\n');
  }
  function speichern(liste, ok) {
    return post('fragen', { rev: bank.rev, text: alsText(liste) }).then(function (r) {
      if (r.errors.length) melde(r.errors[0]);
      else melde(ok);
      bank = r;
      speicher.set('fragen', r.text);
      fragenSeite();
      return r;
    }, function (e) { melde(e.message); });
  }

  function fragenSeite() {
    var themen = [], nach = {};
    bank.list.forEach(function (q) { if (!nach['#' + q.topic]) { nach['#' + q.topic] = []; themen.push(q.topic); } nach['#' + q.topic].push(q); });
    fill(seite, kopf(), el('div.zwei', {},
      el('div', {}, el('div.panel', {}, el('h2', {}, bank.list.length + ' Fragen in ' + themen.length + (themen.length === 1 ? ' Thema' : ' Themen')),
        themen.map(function (t) {
          var d = el('details', { open: offenesThema === t }, el('summary', {}, t + ' (' + nach['#' + t].length + ')'),
            nach['#' + t].map(function (q) {
              return el('div.fragenzeile', {}, el('div', {}, mitBild(q.text), el('div.small.soft', {}, '✓ ', mitBild(q.right), q.wrong.map(function (w) { return [' · ✗ ', mitBild(w)]; }))),
                el('button.mini', { on: function () { formular(q); } }, 'Ändern'),
                sicher('Löschen', 'Sicher?', function () { offenesThema = t; speichern(bank.list.filter(function (x) { return x !== q; }), 'Frage gelöscht.'); }, '.mini'));
            }),
            el('div.row', { style: 'margin:10px 0' }, sicher('Ganzes Thema löschen', 'Alle ' + nach['#' + t].length + ' Fragen löschen?', function () {
              speichern(bank.list.filter(function (x) { return x.topic !== t; }), 'Thema gelöscht.');
            }, '.mini')));
          return d;
        }))),
      el('div', {}, el('div.panel', { id: 'formular' }), el('div.panel', { id: 'einlesen' }), sicherung())));
    formular(null);
    einlesen(themen);
  }

  function formular(alt) {
    var f = $('formular');
    var bilder = {};
    var feld = function (id, name, wert) {
      if (id === 'ft') return [el('label', { htmlFor: id }, name), el('input', { id: id, value: wert || '', autocomplete: 'off' })];
      var z = zerlege(wert), platz = el('span'), wahl = el('input', { type: 'file', accept: 'image/*', className: 'hidden', id: id + 'b' });
      function zeigeBild(b) {
        bilder[id] = b;
        fill(platz, b ? [bildEl(b, '.klein'), el('button.mini', { type: 'button', title: 'Bild entfernen', on: function () { zeigeBild(null); } }, '✕')] :
          el('button.mini', { type: 'button', on: function () { wahl.click(); } }, '🖼 Bild'));
      }
      function nimm(datei) {
        bildSpeichern(datei, id === 'ff' ? 1000 : 600).then(zeigeBild, function (e) { melde(e.message); });
      }
      wahl.addEventListener('change', function () { if (wahl.files[0]) nimm(wahl.files[0]); wahl.value = ''; });
      var text = el('input', { id: id, value: z.text, autocomplete: 'off' });
      text.addEventListener('paste', function (e) { // Screenshot mit Strg+V einfügen
        var d = e.clipboardData && Array.prototype.filter.call(e.clipboardData.files, function (x) { return /^image\//.test(x.type); })[0];
        if (d) { e.preventDefault(); nimm(d); }
      });
      zeigeBild(z.bild);
      return [el('label', { htmlFor: id }, name), el('div.feld', {}, text, platz, wahl)];
    };
    var inhaltVon = function (id) { return sauber($(id).value.replace(/\[bild:[^\]]*\]/gi, '') + (bilder[id] ? ' [bild:' + bilder[id] + ']' : '')); };
    var form = el('form', {}, el('h2', {}, alt ? 'Frage ändern' : 'Neue Frage'), feld('ft', 'Thema', alt ? alt.topic : offenesThema), feld('ff', 'Frage', alt && alt.text),
      feld('f0', 'Richtige Antwort', alt && alt.right), [1, 2, 3].map(function (i) { return feld('f' + i, 'Falsche Antwort ' + i, alt && alt.wrong[i - 1]); }),
      el('div.row', { style: 'margin-top:14px' }, el('button.main', {}, 'Speichern'), alt ? el('button', { type: 'button', on: function () { formular(null); } }, 'Abbrechen') : null));
    form.addEventListener('submit', function (e) {
      e.preventDefault();
      var q = { topic: sauber($('ft').value) || 'Allgemein', text: inhaltVon('ff'), right: inhaltVon('f0'), wrong: [1, 2, 3].map(function (i) { return inhaltVon('f' + i); }) };
      var vier = [q.right].concat(q.wrong);
      if (!q.text || vier.some(function (x) { return !x; })) return melde('Bitte Frage und alle vier Antworten ausfüllen, mit Text oder Bild.');
      if (vier.some(function (x, i) { return vier.indexOf(x) !== i; })) return melde('Zwei Antworten sind gleich.');
      if (bank.list.some(function (x) { return x !== alt && x.topic === q.topic && x.text === q.text; })) return melde('Diese Frage gibt es in dem Thema schon.');
      offenesThema = q.topic;
      speichern(alt ? bank.list.map(function (x) { return x === alt ? q : x; }) : bank.list.concat([q]), 'Gespeichert.').then(function (r) { if (r && !alt) $('ff').focus(); });
    });
    fill(f, form);
    if (alt) { f.scrollIntoView(); $('ff').focus(); }
  }

  function auspacken(f) {
    if (f.size > 300e6) return Promise.reject({ message: 'Die ZIP-Datei ist zu groß (höchstens 300 MB).' });
    return new Promise(function (ok, fail) {
      var r = new FileReader();
      r.onload = function () {
        var daten = new Uint8Array(r.result), l = [];
        try {
          // Zuerst nur das Verzeichnis lesen; entpackt wird erst, was gebraucht wird.
          fflate.unzipSync(daten, { filter: function (d) {
            var pfad = d.name.replace(/\\/g, '/'), name = pfad.split('/').pop(), art = (/\.(\w+)$/.exec(name) || ['', ''])[1].toLowerCase();
            if (/^(__MACOSX|\.)/.test(pfad) || name[0] === '.' || d.originalSize > 60e6) return false;
            if (/^(txt|csv|png|jpe?g|gif|webp|bmp|svg|heic|heif|avif)$/.test(art)) {
              l.push({ namen: varianten(name), blob: function () {
                var x = fflate.unzipSync(daten, { filter: function (y) { return y.name === d.name; } })[d.name];
                var b = new Blob([x], { type: art === 'svg' ? 'image/svg+xml' : /txt|csv/.test(art) ? 'text/plain' : 'image/' + art.replace('jpg', 'jpeg') });
                b.name = varianten(name).pop();
                return b;
              } });
            }
            return false;
          } });
        } catch (e) { return fail({ message: 'Die ZIP-Datei „' + f.name + '“ ist beschädigt oder keine echte ZIP-Datei.' }); }
        if (!l.length) return fail({ message: 'In der ZIP-Datei „' + f.name + '“ sind keine Bilder.' });
        ok(l);
      };
      r.onerror = function () { fail({ message: 'Die ZIP-Datei konnte nicht gelesen werden.' }); };
      r.readAsArrayBuffer(f);
    });
  }
  /** Umlaute in ZIP-Dateinamen: Windows schreibt sie oft im alten DOS-Zeichensatz, der Mac ohne Kennzeichnung in UTF-8. */
  function varianten(name) {
    var l = [name], dos = { '\x84': 'ä', '\x94': 'ö', '\x81': 'ü', '\x8e': 'Ä', '\x99': 'Ö', '\x9a': 'Ü', '\xe1': 'ß' };
    l.push(name.replace(/[\x81\x84\x8e\x94\x99\x9a\xe1]/g, function (c) { return dos[c]; }));
    try { l.push(decodeURIComponent(escape(name))); } catch (e) { /* war kein UTF-8 */ }
    return l;
  }

  function einlesen() {
    var text = el('textarea', { id: 'et', placeholder: 'Thema: Werkstoffe\nWelches Metall ist flüssig bei Raumtemperatur? | Quecksilber | Blei | Zinn | Zink' });
    var datei = el('input', { type: 'file', id: 'ed', accept: '.txt,.csv,.zip,text/plain,text/csv,application/zip', multiple: true }), erg = el('div', { role: 'status' });
    function lese(f, art) {
      return new Promise(function (ok, fail) {
        var r = new FileReader();
        r.onload = function () {
          if (art === 'utf-8' && r.result.indexOf('\uFFFD') >= 0) return lese(f, 'windows-1252').then(ok, fail); // ältere Excel-Dateien
          bilderAus(r.result).then(ok, fail);
        };
        r.onerror = function () { fail({ message: 'Die Datei konnte nicht gelesen werden.' }); };
        r.readAsText(f, art);
      });
    }
    // Eine Sicherungsdatei enthält die Bilder als Zeilen „#bild Kennung Daten“.
    function bilderAus(t) {
      var daten = [];
      t = t.replace(/^#bild ([0-9a-f]{16}) (\S+)[ \t]*\r?\n?/gm, function (_, id, d) { daten.push(d); return ''; });
      t = t.replace(/^#namen (\S+)[ \t]*\r?\n?/gm, function (_, d) {
        try {
          var e = JSON.parse(decodeURIComponent(d)), alle = {}, k;
          for (k in st.crests) alle[k] = st.crests[k];
          for (k in e.crests) alle[k] = e.crests[k];
          einstellen({ own: st.own || e.own, crests: alle });
        } catch (x) { /* unbrauchbare Zeile */ }
        return '';
      });
      if (daten.length) melde(daten.length + ' Bilder werden geladen …');
      return daten.reduce(function (p, d) { return p.then(function () { return hochladen(d); }); }, Promise.resolve()).then(function () { return t; });
    }
    var bilder = el('input', { type: 'file', id: 'eb', accept: 'image/*,.zip,application/zip', multiple: true });
    bilder.addEventListener('change', function () { nimmDateien(bilder); });
    datei.addEventListener('change', function () { nimmDateien(datei); });

    /** Nimmt Fragenliste, einzelne Bilder und ZIP-Dateien an, egal in welchem der beiden Felder sie gewählt wurden. */
    function nimmDateien(feld) {
      var l = Array.prototype.slice.call(feld.files), liste = null;
      feld.value = '';
      if (!l.length) return;
      melde('Dateien werden gelesen …');
      Promise.all(l.map(function (f) {
        return /\.zip$/i.test(f.name) ? auspacken(f) : [{ namen: [f.name], blob: function () { return f; } }];
      })).then(function (alle) {
        alle = [].concat.apply([], alle);
        var listen = alle.filter(function (d) { return /\.(txt|csv)$/i.test(d.namen[0]); });
        var bild = alle.filter(function (d) { return listen.indexOf(d) < 0; });
        if (listen.length > 1) throw { message: 'Bitte nur eine Fragenliste (TXT oder CSV) auf einmal.' };
        liste = listen[0];
        return (liste ? lese(liste.blob(), 'utf-8').then(function (t) { text.value = t; }) : Promise.resolve()).then(function () { return zuordnen(bild); }).then(function (n) {
          if (!n && !liste) return melde(text.value.trim() ? 'Keiner der Dateinamen kommt im Text als [bild:…] vor.' : 'Bitte zuerst die Fragen einfügen, dann die Bilder wählen.');
          pruefe();
        });
      }).catch(function (e) { melde(e.message || 'Die Datei kann ich nicht lesen.'); });
    }
    function gleich(name) { return (name.normalize ? name.normalize('NFC') : name).trim().toLowerCase(); }
    /** Lädt nur die Bilder hoch, die im Text vorkommen, und setzt ihre Kennung ein. */
    function zuordnen(l) {
      var n = 0, muster = /\[bild:\s*([^\]|]*?)\s*\]/gi;
      return l.reduce(function (p, d) {
        var namen = d.namen.map(gleich);
        return p.then(function () {
          var da = false;
          text.value.replace(muster, function (_, x) { if (namen.indexOf(gleich(x)) >= 0) da = true; });
          return da ? bildSpeichern(d.blob()) : null;
        }).then(function (id) {
          if (!id) return;
          n++;
          text.value = text.value.replace(muster, function (ganz, x) { return namen.indexOf(gleich(x)) < 0 ? ganz : '[bild:' + id + ']'; });
        });
      }, Promise.resolve()).then(function () { return n; });
    }
    function pruefe() {
      if (!text.value.trim()) return melde('Bitte zuerst Fragen einfügen oder eine Datei wählen.');
      post('pruefen', { text: text.value }).then(function (r) {
        fill(erg, el('p', {}, el('b', {}, r.count + (r.count === 1 ? ' Frage' : ' Fragen') + ' erkannt.')),
          r.errors.length ? el('div', {}, el('p.gold', {}, (r.errors.length === 1 ? 'Eine Stelle' : r.errors.length + ' Stellen') + ' konnte ich nicht lesen:'), r.errors.slice(0, 15).map(function (x) { return el('p.small', {}, x); })) : null,
          r.count ? el('div.row', {}, el('button.main', { on: function () { uebernimm(r.text, false); } }, 'Zu den vorhandenen dazu'),
            sicher('Alle vorhandenen ersetzen', 'Alte Fragen löschen?', function () { uebernimm(r.text, true); })) : null);
      }, function (e) { melde(e.message); });
    }
    function uebernimm(neu, ersetzen) {
      post('fragen', { rev: bank.rev, text: (ersetzen ? '' : bank.text + '\n') + neu }).then(function (r) {
        bank = r;
        speicher.set('fragen', r.text);
        fragenSeite();
        melde('Gespeichert, jetzt ' + r.count + ' Fragen.');
      }, function (e) { melde(e.message); });
    }
    fill($('einlesen'), el('h2', {}, 'Viele Fragen auf einmal'),
      el('label', { htmlFor: 'et' }, 'Hier einfügen, zum Beispiel aus Excel oder Word'), text, el('label', { htmlFor: 'ed' }, 'oder Textdatei, CSV-Datei oder ZIP-Datei mit Fragenliste und Bildern wählen'), datei,
      el('label', { htmlFor: 'eb' }, 'Bilder, die im Text als [bild:dateiname.jpg] stehen (mehrere auf einmal oder als ZIP-Datei)'), bilder,
      el('div.row', { style: 'margin-top:12px' }, el('button.main', { on: pruefe }, 'Prüfen')), erg,
      el('details', {}, el('summary', {}, 'Welche Schreibweisen gehen?'),
        el('p', {}, 'Aus Excel: Spalten Frage, richtige Antwort und drei falsche Antworten. Steht davor noch eine Spalte mit dem Thema, wird sie erkannt. Einfach markieren, kopieren und einfügen.'),
        el('p', {}, 'Aus Word: Frage in eine Zeile, darunter die vier Antworten. Hinter die richtige kommt ein Stern *.'),
        el('p', {}, 'Als Text: Frage | richtig | falsch | falsch | falsch. Eine Zeile „Thema: Name“ beginnt ein neues Thema.'),
        el('p', {}, 'Mit Bildern: An die Stelle des Bildes [bild:zahnrad.jpg] schreiben, bei der Frage oder bei einer Antwort. Danach oben die Bilddateien auswählen, einzeln oder alle zusammen als ZIP-Datei. Liegt die Fragenliste als TXT oder CSV mit in der ZIP-Datei, reicht diese eine Datei. Bilder direkt aus Word oder Excel werden nicht mitkopiert.')));
  }

  function sicherung() {
    var knopf = el('button', {
      on: function () {
        var ids = {}, namen = st.own || Object.keys(st.crests).length ? '#namen ' + encodeURIComponent(JSON.stringify({ own: st.own, crests: st.crests })) + '\n' : '';
        for (var c in st.crests) ids[st.crests[c]] = true;
        (bank.text.match(/\[bild:[0-9a-f]{16}\]/g) || []).forEach(function (x) { ids[x.slice(6, 22)] = true; });
        knopf.disabled = true;
        var teile = [], fehlt = 0;
        Object.keys(ids).reduce(function (p, id) {
          return p.then(function () { return holeBild(id); }).then(function (d) { if (d) teile.push('#bild ' + id + ' ' + d); else fehlt++; });
        }, Promise.resolve()).then(function () {
          knopf.disabled = false;
          var t = '\uFEFF' + bank.text + (namen ? '\n' + namen : '') + (teile.length ? '\n' + teile.join('\n') + '\n' : '');
          var a = el('a', { download: 'quizturnier-fragen.txt', href: URL.createObjectURL(new Blob([t.replace(/\n/g, '\r\n')], { type: 'text/plain;charset=utf-8' })) });
          document.body.appendChild(a);
          a.click();
          document.body.removeChild(a);
          if (fehlt) melde(fehlt + ' Bilder fehlen und sind nicht in der Sicherung.');
        });
      }
    }, 'Fragen als Datei sichern');
    return el('div.panel', {}, el('h2', {}, 'Sicherung'), el('p.small.soft', {}, 'Die Datei enthält alle Fragen und Bilder. Sie kann oben jederzeit wieder eingelesen werden, auch an einem anderen Gerät.'), knopf);
  }
  /** Bild als Text (Base64): aus dem Lager dieses Browsers oder vom Raum. */
  function holeBild(id) {
    return imLager('get', id).then(function (d) {
      return d || fetch('/bild/' + id).then(function (r) { if (!r.ok) throw 0; return r.blob(); }).then(function (b) {
        return new Promise(function (ok) {
          var r = new FileReader();
          r.onload = function () { var x = r.result.split(',')[1]; imLager('put', id, x).then(function () { ok(x); }); };
          r.readAsDataURL(b);
        });
      }).catch(function () { return null; });
    });
  }

  if (key) hole(); else anmelden();
})();
