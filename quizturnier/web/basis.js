/* Gemeinsame Helfer. Bewusst einfaches JavaScript, damit auch ältere Handys mitmachen. */
var $ = function (id) { return document.getElementById(id); };

/** Baut ein Element. Texte werden immer als Text eingesetzt, nie als HTML. */
function el(tag, attrs) {
  var p = tag.split('.'), e = document.createElement(p[0] || 'div');
  if (p.length > 1) e.className = p.slice(1).join(' ');
  for (var k in attrs || {}) {
    if (k === 'on') e.addEventListener('click', attrs[k]);
    else if (k in e && k !== 'list') e[k] = attrs[k];
    else e.setAttribute(k, attrs[k]);
  }
  for (var i = 2; i < arguments.length; i++) add(e, arguments[i]);
  return e;
}
function add(e, c) {
  if (c === null || c === undefined || c === false) return;
  if (Array.isArray(c)) c.forEach(function (x) { add(e, x); });
  else e.appendChild(typeof c === 'object' ? c : document.createTextNode(String(c)));
}
function fill(target) {
  while (target.firstChild) target.removeChild(target.firstChild);
  for (var i = 1; i < arguments.length; i++) add(target, arguments[i]);
}

function api(method, path, data, headers) {
  return new Promise(function (ok, fail) {
    var body = Object.keys(data || {}).map(function (k) { return k + '=' + encodeURIComponent(data[k]); }).join('&');
    var x = new XMLHttpRequest();
    x.open(method, '/api/' + path + (method === 'GET' && body ? '?' + body : ''));
    x.timeout = 8000;
    for (var h in headers || {}) x.setRequestHeader(h, headers[h]);
    x.onload = function () {
      var r = null;
      try { r = JSON.parse(x.responseText); } catch (e) { /* keine Antwort vom Raum */ }
      if (x.status === 200 && r) ok(r);
      else fail({ status: r ? x.status : 0, message: r && r.error || 'Keine Verbindung zum Raum.' });
    };
    x.onerror = x.ontimeout = function () { fail({ status: 0, message: 'Keine Verbindung zum Raum.' }); };
    x.send(method === 'GET' ? null : body);
  });
}

var meldungTimer;
function melde(text) {
  var m = $('meldung') || document.body.appendChild(el('div', { id: 'meldung', role: 'status' }));
  m.textContent = text;
  m.className = '';
  clearTimeout(meldungTimer);
  meldungTimer = setTimeout(function () { m.className = 'hidden'; }, 4500);
}
function offline(an) {
  var o = $('offline');
  if (an && !o) document.body.insertBefore(el('div', { id: 'offline', role: 'status' }, 'Keine Verbindung zum Raum. Ich versuche es weiter …'), document.body.firstChild);
  if (!an && o) o.parentNode.removeChild(o);
}
/** Texte dürfen ein Bild enthalten: „Was ist das? [bild:0123456789abcdef]“. */
function zerlege(s) {
  var m = /\[bild:([0-9a-f]{16})\]/.exec(s || '');
  return { text: m ? s.replace(m[0], '').trim() : s || '', bild: m ? m[1] : null };
}
function bildEl(id, klasse, alt) { return el('img' + (klasse || ''), { src: '/bild/' + id, alt: alt || 'Bild', draggable: false }); }
function mitBild(s) {
  var z = zerlege(s);
  return [z.text, z.bild ? bildEl(z.bild, '.klein') : null];
}
var speicher = {
  get: function (k) { try { return localStorage.getItem('quiz.' + k); } catch (e) { return null; } },
  set: function (k, v) { try { if (v === null) localStorage.removeItem('quiz.' + k); else localStorage.setItem('quiz.' + k, v); return true; } catch (e) { return false; } }
};
function sek(ms) { return (ms / 1000).toFixed(1).replace('.', ',') + ' s'; }

/** Während ein Finger oder die Maus gedrückt ist, wird nicht neu gezeichnet, sonst geht das Antippen verloren. */
var gedrueckt = false;
(function () {
  var los = function () { setTimeout(function () { gedrueckt = false; }, 80); };
  var an = window.PointerEvent ? ['pointerdown', 'pointerup', 'pointercancel'] : ['touchstart', 'touchend', 'touchcancel'];
  document.addEventListener(an[0], function () { gedrueckt = true; }, true);
  document.addEventListener(an[1], los, true);
  document.addEventListener(an[2], los, true);
})();

function svg(tag, attrs, text) {
  var e = document.createElementNS('http://www.w3.org/2000/svg', tag);
  for (var k in attrs) e.setAttribute(k, attrs[k]);
  if (text) e.textContent = text;
  return e;
}
/** Eigenes Bild des Lehrers oder ein einfacher Schild in den Vereinsfarben. */
function wappen(w) {
  if (!w) return null;
  if (w.i) return el('img.wappen', { src: '/bild/' + w.i, alt: '' });
  var h = parseInt(w.a.slice(1), 16), hell = (h >> 16) * 0.3 + (h >> 8 & 255) * 0.59 + (h & 255) * 0.11 > 150;
  var s = svg('svg', { viewBox: '0 0 40 46', 'class': 'wappen', 'aria-hidden': 'true' }), form = 'M3 3h34v22c0 9-8 15-17 18C11 40 3 34 3 25z';
  s.appendChild(svg('path', { d: form, fill: w.a }));
  s.appendChild(svg('path', { d: 'M3 3h34v8H3z', fill: w.b }));
  s.appendChild(svg('path', { d: form, fill: 'none', stroke: '#fff', 'stroke-width': 2.5 }));
  s.appendChild(svg('text', { x: 20, y: 27, 'text-anchor': 'middle', 'font-size': w.k.length > 2 ? 13 : 15, 'font-weight': 800, 'font-family': 'system-ui, sans-serif', fill: hell ? '#111' : '#fff' }, w.k));
  return s;
}

function qr(text) {
  var q = qrcode(0, 'M');
  q.addData(text);
  q.make();
  var n = q.getModuleCount(), d = '';
  for (var r = 0; r < n; r++) for (var c = 0; c < n; c++) if (q.isDark(r, c)) d += 'M' + (c + 2) + ' ' + (r + 2) + 'h1v1h-1z';
  var ns = 'http://www.w3.org/2000/svg', s = document.createElementNS(ns, 'svg'), p = document.createElementNS(ns, 'path');
  s.setAttribute('viewBox', '0 0 ' + (n + 4) + ' ' + (n + 4));
  s.setAttribute('shape-rendering', 'crispEdges');
  s.setAttribute('role', 'img');
  s.setAttribute('aria-label', 'QR-Code zum Beitreten');
  p.setAttribute('d', d);
  s.appendChild(p);
  return el('div.qr', {}, s);
}

/* ---------- Turnierbaum ---------- */
function seite(m, s, live) {
  if (!s) return el('div.seite.aus', {}, el('span', {}, m.decided ? m.reason === 'spielfrei' ? 'spielfrei' : 'Freilos' : '…'));
  var info = live && s.right >= 0 && !m.decided ? 'Frage ' + s.done : s.right >= 0 && m.decided ? sek(s.ms) : '';
  return el('div.seite' + (m.decided && !m.draw && m.reason !== 'spielfrei' ? s.won ? '.sieg' : '.aus' : ''), {},
    wappen(s.w), el('span', { title: s.name }, s.name), el('em', {}, info), el('b', {}, s.right >= 0 ? s.right : ''));
}
function paar(m, live, ich) {
  return el('div.paar' + (ich && (m.a && m.a.name === ich || m.b && m.b.name === ich) ? '.mein' : '') + (live && !m.decided ? '.live' : ''), { title: m.reason }, seite(m, m.a, live), seite(m, m.b, live));
}
function rundenName(n) {
  return { 1: 'Finale', 2: 'Halbfinale', 4: 'Viertelfinale', 8: 'Achtelfinale', 16: 'Sechzehntelfinale' }[n] || 'Runde der letzten ' + 2 * n;
}
/** Große Runden als Raster, ab dem Achtelfinale als Baum bis zum Finale. */
function turnierbaum(b) {
  var rs = b.rounds;
  if (!rs.length) return null;
  var last = rs[rs.length - 1], live = b.state === 'ROUND';
  if (last.day) return el('div.liga', {}, el('div', {}, runde(last, live)), tabelle(b));
  if (last.pre || last.matches.length > 8) return runde(last, live);
  var cols = rs.filter(function (r) { return !r.pre && !r.day && r.matches.length <= 8; }).map(function (r) {
    return { name: r.name, m: r.matches.map(function (m) { return paar(m, live && r === last); }) };
  });
  for (var n = last.matches.length / 2; n >= 1; n /= 2) {
    var l = [];
    for (var i = 0; i < n; i++) l.push(paar({ a: null, b: null, decided: false, reason: '' }, false));
    cols.push({ name: rundenName(n), m: l });
  }
  var baum = el('div.baum', {}, cols.map(function (c) { return el('div.spalte', {}, el('h3', {}, c.name), el('div.paare', {}, c.m)); }));
  return b.table.length ? el('div', {}, baum, el('div', { style: 'margin-top:20px' }, tabelle(b))) : baum;
}
function runde(r, live, ich) {
  return el('div', {}, el('h2.center', {}, r.name), el('div.raster', {}, r.matches.map(function (m) { return paar(m, live, ich); })));
}
/** Liga-Tabelle; ich = eigener Name zum Hervorheben. */
function tabelle(b, ich) {
  if (!b.table.length) return null;
  return el('div.tabelle', {}, el('table', {}, el('tr', {}, ['', 'Spieler', 'Sp', 'S', 'U', 'N', 'Richtige', 'Diff', 'Zeit', 'Pkt'].map(function (t, i) {
    return el('th' + (i > 1 ? '.z' : '') + (i > 2 && i < 7 || i === 8 ? '.breit2' : ''), {}, t);
  })), b.table.map(function (z, i) {
    var d = z.plus - z.minus;
    return el('tr' + (b.finals && i < Math.min(4, b.table.length < 4 ? 2 : 4) ? '.weiter' : '') + (z.name === ich ? '.ich' : ''), {}, el('td.z', {}, i + 1), el('td.name', {}, wappen(z.w), z.name),
      el('td.z', {}, z.g), el('td.z.breit2', {}, z.s), el('td.z.breit2', {}, z.u), el('td.z.breit2', {}, z.v), el('td.z.breit2', {}, z.plus + ':' + z.minus),
      el('td.z', {}, d > 0 ? '+' + d : d), el('td.z.breit2', {}, sek(z.ms)), el('td.z', {}, el('b', {}, z.p)));
  })));
}
function nachruecker(b) {
  var r = b.rounds.filter(function (x) { return x.lucky.length; })[0];
  if (!r || b.rounds.length !== 2 || b.state !== 'PAUSE') return null;
  return el('p.center', {}, 'Als beste Verlierer rücken nach: ', el('b', {}, r.lucky.join(', ')));
}
function siegerehrung(b) {
  var f = b.rounds[b.rounds.length - 1], m = f && f.matches[0], zweiter = f && f.day ? b.table[1] : m && (m.a && m.a.won ? m.b : m.a), sieger = f && f.day ? b.table[0] : m && (m.a && m.a.won ? m.a : m.b);
  return el('div.sieger', {}, el('p', {}, f && f.day ? '🏆 Meister' : '🏆 Turniersieg'), el('div.big', {}, b.champion && sieger ? wappen(sieger.w) : null, ' ', b.champion || 'Niemand'),
    b.champion && zweiter ? el('p.soft', {}, 'Platz 2: ' + zweiter.name) : null);
}
