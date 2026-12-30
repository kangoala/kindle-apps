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
  if (!s) return el('div.seite.aus', {}, el('span', {}, m.decided ? 'Freilos' : '…'));
  var info = live && s.right >= 0 && !m.decided ? 'Frage ' + s.done : s.right >= 0 && m.decided ? sek(s.ms) : '';
  return el('div.seite' + (m.decided ? s.won ? '.sieg' : '.aus' : ''), {},
    el('span', { title: s.name }, s.name), el('em', {}, info), el('b', {}, s.right >= 0 ? s.right : ''));
}
function paar(m, live) {
  return el('div.paar' + (live && !m.decided ? '.live' : ''), { title: m.reason }, seite(m, m.a, live), seite(m, m.b, live));
}
function rundenName(n) {
  return { 1: 'Finale', 2: 'Halbfinale', 4: 'Viertelfinale', 8: 'Achtelfinale', 16: 'Sechzehntelfinale' }[n] || 'Runde der letzten ' + 2 * n;
}
/** Große Runden als Raster, ab dem Achtelfinale als Baum bis zum Finale. */
function turnierbaum(b) {
  var rs = b.rounds;
  if (!rs.length) return null;
  var last = rs[rs.length - 1], live = b.state === 'ROUND';
  if (last.pre || last.matches.length > 8) return runde(last, live);
  var cols = rs.filter(function (r) { return !r.pre && r.matches.length <= 8; }).map(function (r) {
    return { name: r.name, m: r.matches.map(function (m) { return paar(m, live && r === last); }) };
  });
  for (var n = last.matches.length / 2; n >= 1; n /= 2) {
    var l = [];
    for (var i = 0; i < n; i++) l.push(paar({ a: null, b: null, decided: false, reason: '' }, false));
    cols.push({ name: rundenName(n), m: l });
  }
  return el('div.baum', {}, cols.map(function (c) { return el('div.spalte', {}, el('h3', {}, c.name), el('div.paare', {}, c.m)); }));
}
function runde(r, live) {
  return el('div', {}, el('h2.center', {}, r.name), el('div.raster', {}, r.matches.map(function (m) { return paar(m, live); })));
}
function nachruecker(b) {
  var r = b.rounds.filter(function (x) { return x.lucky.length; })[0];
  if (!r || b.rounds.length !== 2 || b.state !== 'PAUSE') return null;
  return el('p.center', {}, 'Als beste Verlierer rücken nach: ', el('b', {}, r.lucky.join(', ')));
}
function siegerehrung(b) {
  var f = b.rounds[b.rounds.length - 1], m = f && f.matches[0], zweiter = m && (m.a && m.a.won ? m.b : m.a);
  return el('div.sieger', {}, el('p', {}, '🏆 Turniersieg'), el('div.big', {}, b.champion || 'Niemand'),
    b.champion && zweiter ? el('p.soft', {}, 'Platz 2: ' + zweiter.name) : null);
}
