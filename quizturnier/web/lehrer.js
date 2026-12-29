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
    get('state').then(function (s) {
      offline(false);
      st = s;
      if (geprueft !== s.epoch) { geprueft = s.epoch; wiederherstellen(); } // neue Kennung = Server wurde neu gestartet
      zeige();
      timer = setTimeout(hole, 1000);
    }, function (e) {
      if (e.status === 403) { speicher.set('lehrer', null); return anmelden(); }
      offline(true);
      timer = setTimeout(hole, 2000);
    });
  }

  /** Im Internet vergisst der Raum nach einer Pause die Fragen; dieser Browser hebt eine Kopie auf. */
  function wiederherstellen() {
    var k = speicher.get('fragen');
    if (st.custom || !k) return;
    tu('fragen', { rev: st.rev, text: k }).then(function (r) { if (r) melde(r.count + ' eigene Fragen wiederhergestellt.'); });
  }

  function link() {
    var lokal = /^(localhost|127\.)/.test(location.hostname);
    if (!lokal) return location.origin;
    if (st.urls.indexOf(adresse) < 0) adresse = st.urls[0] || null;
    return adresse;
  }

  function zeige() {
    if (tab === 'fragen') return;
    st.startIn = Math.ceil(st.startIn / 1000);
    st.autoIn = Math.ceil(st.autoIn / 1000);
    var neu = JSON.stringify(st);
    if (neu === bild) return;
    // Nicht neu zeichnen, während eine Auswahl offen oder ein Knopf scharf ist.
    var a = document.activeElement;
    if (bild && (a && a.tagName === 'SELECT' || seite.querySelector('.armed'))) return;
    bild = neu;
    var offen = Array.prototype.map.call(seite.querySelectorAll('details[open]'), function (d) { return d.id; });
    fill(seite, kopf(), st.state === 'LOBBY' ? lobby() : turnier());
    offen.forEach(function (id) { if ($(id)) $(id).open = true; });
  }

  function kopf() {
    var a = link();
    return el('div.kopf', {}, el('h1', {}, 'Quiz-Turnier'),
      el('button' + (tab === 'raum' ? '.main' : ''), { on: function () { tab = 'raum'; bild = ''; hole(); } }, 'Raum'),
      el('button' + (tab === 'fragen' ? '.main' : ''), { on: fragen }, 'Fragen bearbeiten'),
      el('a.btn', { href: '/beamer#' + st.code + (a ? ',' + encodeURIComponent(a) : ''), target: '_blank', rel: 'noopener' }, 'Beamer-Ansicht'));
  }

  // ---------- Vor dem Start
  function einstellen(neu) {
    var s = { n: st.n, seconds: st.seconds, auto: st.auto ? 1 : 0, practice: st.practiceOk ? 1 : 0, off: st.topics.filter(function (t) { return !t.on; }).map(function (t) { return t.name; }).join('\n') };
    for (var k in neu) s[k] = neu[k];
    if (document.activeElement) document.activeElement.blur();
    tu('settings', s);
  }
  function wahl(id, werte, wert, einheit, fn) {
    return el('select', { id: id, onchange: function () { fn(this.value); } }, werte.map(function (w) { return el('option', { value: w, selected: w === wert }, w + einheit); }));
  }
  function haken(text, an, fn) {
    return el('label.check', {}, el('input', { type: 'checkbox', checked: an, onchange: function () { fn(this.checked ? 1 : 0); } }), text);
  }
  function leute() {
    return el('div.leute', {}, st.players.map(function (p) {
      return el('span' + (p.on ? '' : '.weg'), { title: p.on ? 'verbunden' : 'keine Verbindung' }, p.name, sicher('✕', '✕?', function () { tu('kick', { id: p.id }); }));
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
    var runden = plan(n);
    var regeln = el('div.panel', {}, el('h2', {}, 'Turnier'),
      el('div.row', {}, el('div.grow', {}, el('label', { htmlFor: 'n' }, 'Fragen je Duell'), wahl('n', [3, 5, 7, 9, 11, 13, 15], st.n, '', function (w) { einstellen({ n: w }); })),
        el('div.grow', {}, el('label', { htmlFor: 'sek' }, 'Zeit je Frage'), wahl('sek', [10, 15, 20, 30, 45, 60, 90], st.seconds, ' Sekunden', function (w) { einstellen({ seconds: w }); }))),
      haken('Nächste Runde startet von selbst', st.auto, function (x) { einstellen({ auto: x }); }),
      haken('Wer gerade nicht spielt, darf Übungsfragen beantworten', st.practiceOk, function (x) { einstellen({ practice: x }); }),
      el('h3', { style: 'margin-top:18px' }, 'Themen'),
      st.topics.length ? st.topics.map(function (t) {
        return haken(t.name + ' (' + t.count + ')', t.on, function (x) {
          einstellen({ off: st.topics.filter(function (y) { return y === t ? !x : !y.on; }).map(function (y) { return y.name; }).join('\n') });
        });
      }) : el('p', {}, 'Es gibt noch keine Fragen.'),
      el('p.soft.small', {}, st.pool + ' Fragen ausgewählt.' + (n > 1 && st.pool < runden.length * st.n ? ' Für ' + runden.length + ' Runden ohne Wiederholung wären ' + runden.length * st.n + ' gut.' : '')),
      n > 1 ? el('p', {}, 'Ablauf: ' + runden.join(', ')) : null,
      el('button.main', { style: 'width:100%;font-size:1.25rem;margin-top:8px', disabled: n < 2, on: function () { schlaf(); tu('start'); } }, n < 2 ? 'Mindestens 2 Spieler nötig' : 'Turnier starten'));
    return el('div.zwei', {}, el('div', {}, beitritt, spieler), el('div', {}, regeln));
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
    if (st.state === 'ROUND') knopf = el('div.row', {}, el('h2.grow', { style: 'margin:0' }, st.startIn > 0 ? r.name + ' beginnt in ' + st.startIn : r.name + ': noch ' + offen + (offen === 1 ? ' Duell' : ' Duelle')),
      sicher('Runde jetzt beenden', 'Offene Fragen zählen als falsch. Beenden?', function () { tu('endround'); }));
    else if (st.state === 'PAUSE') knopf = el('div.row', {}, el('h2.grow', { style: 'margin:0' }, 'Runde beendet' + (st.autoIn >= 0 ? ', weiter in ' + st.autoIn + ' s' : '')),
      el('button.main', { style: 'font-size:1.2rem', on: function () { schlaf(); tu('next'); } }, r.name + ' starten'));
    else knopf = el('div.row', { style: 'justify-content:center' }, el('button.main', { on: function () { tu('lobby'); } }, 'Neues Turnier mit denselben Schülern'),
      sicher('Raum leeren und neuen Code', 'Alle Schüler entfernen?', function () { tu('newroom'); }));
    return el('div', {}, el('div.panel', { style: 'margin-bottom:16px' }, st.state === 'FINISHED' ? siegerehrung(st) : null, knopf), nachruecker(st), turnierbaum(st),
      st.state === 'FINISHED' ? auswertung() : null,
      el('details', { id: 'leute', style: 'margin-top:18px' }, el('summary', {}, 'Teilnehmer (' + st.players.length + '), Raum-Code ' + st.code), leute()),
      el('div.row', { style: 'margin-top:12px' }, haken('Nächste Runde startet von selbst', st.auto, function (x) { einstellen({ auto: x }); }),
        haken('Üben erlaubt', st.practiceOk, function (x) { einstellen({ practice: x }); }),
        st.state !== 'FINISHED' ? sicher('Turnier abbrechen', 'Wirklich abbrechen?', function () { tu('lobby'); }, '.mini') : null));
  }
  function auswertung() {
    if (!st.hard.length) return null;
    return el('div.panel', { style: 'margin-top:16px' }, el('h2', {}, 'Diese Fragen fielen schwer'),
      el('table', {}, el('tr', {}, el('th', {}, 'Frage'), el('th', {}, 'Richtige Antwort'), el('th', {}, 'Richtig')),
        st.hard.map(function (h) { return el('tr', {}, el('td', {}, h.text), el('td', {}, h.right), el('td', {}, h.correct + ' von ' + h.asked)); })));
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
              return el('div.fragenzeile', {}, el('div', {}, q.text, el('div.small.soft', {}, '✓ ' + q.right + ' · ✗ ' + q.wrong.join(' · ✗ '))),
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
    var feld = function (id, name, wert) { return [el('label', { htmlFor: id }, name), el('input', { id: id, value: wert || '', autocomplete: 'off' })]; };
    var form = el('form', {}, el('h2', {}, alt ? 'Frage ändern' : 'Neue Frage'), feld('ft', 'Thema', alt ? alt.topic : offenesThema), feld('ff', 'Frage', alt && alt.text),
      feld('f0', 'Richtige Antwort', alt && alt.right), [1, 2, 3].map(function (i) { return feld('f' + i, 'Falsche Antwort ' + i, alt && alt.wrong[i - 1]); }),
      el('div.row', { style: 'margin-top:14px' }, el('button.main', {}, 'Speichern'), alt ? el('button', { type: 'button', on: function () { formular(null); } }, 'Abbrechen') : null));
    form.addEventListener('submit', function (e) {
      e.preventDefault();
      var q = { topic: sauber($('ft').value) || 'Allgemein', text: sauber($('ff').value), right: sauber($('f0').value), wrong: [1, 2, 3].map(function (i) { return sauber($('f' + i).value); }) };
      var vier = [q.right].concat(q.wrong);
      if (!q.text || vier.some(function (x) { return !x; })) return melde('Bitte Frage und alle vier Antworten ausfüllen.');
      if (vier.some(function (x, i) { return vier.indexOf(x) !== i; })) return melde('Zwei Antworten sind gleich.');
      if (bank.list.some(function (x) { return x !== alt && x.topic === q.topic && x.text === q.text; })) return melde('Diese Frage gibt es in dem Thema schon.');
      offenesThema = q.topic;
      speichern(alt ? bank.list.map(function (x) { return x === alt ? q : x; }) : bank.list.concat([q]), 'Gespeichert.').then(function (r) { if (r && !alt) $('ff').focus(); });
    });
    fill(f, form);
    if (alt) { f.scrollIntoView(); $('ff').focus(); }
  }

  function einlesen() {
    var text = el('textarea', { id: 'et', placeholder: 'Thema: Werkstoffe\nWelches Metall ist flüssig bei Raumtemperatur? | Quecksilber | Blei | Zinn | Zink' });
    var datei = el('input', { type: 'file', id: 'ed', accept: '.txt,.csv,text/plain,text/csv' }), erg = el('div', { role: 'status' });
    datei.addEventListener('change', function () { if (datei.files[0]) lese(datei.files[0], 'utf-8'); });
    function lese(f, art) {
      var r = new FileReader();
      r.onload = function () {
        if (art === 'utf-8' && r.result.indexOf('\uFFFD') >= 0) return lese(f, 'windows-1252'); // ältere Excel-Dateien
        text.value = r.result;
        pruefe();
      };
      r.readAsText(f, art);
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
      el('label', { htmlFor: 'et' }, 'Hier einfügen, zum Beispiel aus Excel oder Word'), text, el('label', { htmlFor: 'ed' }, 'oder Textdatei bzw. CSV-Datei wählen'), datei,
      el('div.row', { style: 'margin-top:12px' }, el('button.main', { on: pruefe }, 'Prüfen')), erg,
      el('details', {}, el('summary', {}, 'Welche Schreibweisen gehen?'),
        el('p', {}, 'Aus Excel: Spalten Frage, richtige Antwort und drei falsche Antworten. Steht davor noch eine Spalte mit dem Thema, wird sie erkannt. Einfach markieren, kopieren und einfügen.'),
        el('p', {}, 'Aus Word: Frage in eine Zeile, darunter die vier Antworten. Hinter die richtige kommt ein Stern *.'),
        el('p', {}, 'Als Text: Frage | richtig | falsch | falsch | falsch. Eine Zeile „Thema: Name“ beginnt ein neues Thema.')));
  }

  function sicherung() {
    var a = el('a.btn', { download: 'quizturnier-fragen.txt', href: URL.createObjectURL(new Blob(['\uFEFF' + bank.text.replace(/\n/g, '\r\n')], { type: 'text/plain;charset=utf-8' })) }, 'Fragen als Datei sichern');
    return el('div.panel', {}, el('h2', {}, 'Sicherung'), el('p.small.soft', {}, 'Die Datei kann oben jederzeit wieder eingelesen werden, auch an einem anderen Gerät.'), a);
  }

  if (key) hole(); else anmelden();
})();
