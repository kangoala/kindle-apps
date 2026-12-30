/* Anzeige für Beamer oder Fernseher. Adresse: /beamer#CODE oder /beamer#CODE,http://adresse */
(function () {
  var inhalt = $('inhalt'), t = decodeURIComponent(location.hash.slice(1)).split(','), code = t[0], adresse = t[1] || location.origin, alt = '';
  function frage(text) {
    var c = el('input', { id: 'c', inputMode: 'numeric', maxLength: 4, style: 'max-width:200px' });
    var f = el('form.center', {}, el('h1', {}, 'Quiz-Turnier'), el('p', {}, text), el('label', { htmlFor: 'c' }, 'Raum-Code'), c, ' ', el('button.main', {}, 'Anzeigen'));
    f.addEventListener('submit', function (e) { e.preventDefault(); code = c.value.trim(); location.hash = code; alt = ''; hole(); });
    fill(inhalt, f);
  }
  function hole() {
    api('GET', 'board', { c: code }).then(function (b) {
      offline(false);
      zeige(b);
      setTimeout(hole, 1000);
    }, function (e) {
      if (e.status) return frage(code ? e.message : 'Diese Seite zeigt das Turnier groß für alle.');
      offline(true);
      setTimeout(hole, 2000);
    });
  }
  function zeige(b) {
    var s = Math.ceil(b.startIn / 1000), a = b.autoIn < 0 ? -1 : Math.ceil(b.autoIn / 1000);
    b.startIn = s;
    b.autoIn = a;
    var neu = JSON.stringify(b);
    if (neu === alt) return;
    alt = neu;
    if (b.state === 'LOBBY') {
      var link = adresse + '/#' + b.code;
      return fill(inhalt, el('h1.center', {}, 'Quiz-Turnier: Macht mit!'),
        el('div.beitritt', {}, qr(link), el('div', {}, el('p.soft', {}, 'QR-Code scannen oder im Browser öffnen'), el('div.adresse', {}, adresse),
          el('p.soft', { style: 'margin-top:1em' }, 'Raum-Code'), el('div.code', {}, b.code))),
        el('p.center', {}, b.players.length ? b.players.length + ' im Raum' : 'Noch niemand im Raum'),
        el('div.leute', {}, b.players.map(function (p) { return el('span.fest' + (p.on ? '' : '.weg'), {}, wappen(p.w), p.name); })));
    }
    fill(inhalt,
      b.state === 'FINISHED' ? siegerehrung(b) : null,
      b.state === 'ROUND' && s > 0 ? el('div.center', {}, el('div.big.gold', {}, s)) : null,
      nachruecker(b), turnierbaum(b),
      b.state === 'PAUSE' ? el('p.center.gold', { style: 'margin-top:1em' }, 'Als Nächstes: ' + b.rounds[b.rounds.length - 1].name + (a >= 0 ? ' in ' + a + ' s' : '')) : null,
      b.practice.length ? el('p.center.soft', { style: 'margin-top:1em' }, 'Fleißigste Übende: ' + b.practice.map(function (p) { return p.name + ' (' + p.right + ')'; }).join(', ')) : null);
  }
  if (code) hole(); else frage('Diese Seite zeigt das Turnier groß für alle.');
})();
