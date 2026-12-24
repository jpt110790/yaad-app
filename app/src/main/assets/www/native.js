/* Yaad Android bridge — loaded only inside the app (before the main script). */
(function () {
  var N = window.YaadNative;
  if (!N) return;
  var seq = 0, cbs = {};
  window.__yaadResolve = function (id, ok, val) {
    var c = cbs[id]; if (!c) return; delete cbs[id];
    if (ok) c.res(val); else { var e = new Error(val || "error"); e.code = val || "error"; c.rej(e); }
  };
  window.nativeCall = function (fn) {
    var args = Array.prototype.slice.call(arguments, 1);
    return new Promise(function (res, rej) {
      var id = String(++seq); cbs[id] = { res: res, rej: rej };
      try { N[fn].apply(N, args.concat([id])); } catch (e) { delete cbs[id]; rej(e); }
    });
  };

  /* speak-to-type via Android's speech recognizer */
  var h = { f: [], p: [], s: [] }, active = false;
  window.__yaadSpeech = function (ok, text) {
    active = false;
    if (ok && text) h.f.forEach(function (f) { f({ text: text }); });
    h.s.forEach(function (f) { f({ state: "idle", reason: ok ? "stopped" : (text || "upstream_error") }); });
  };
  var dictation = {
    start: function () {
      if (active) return Promise.resolve();
      active = true;
      h.s.forEach(function (f) { f({ state: "listening" }); });
      N.startSpeech(window.__yaadSpeechLang || "");
      return Promise.resolve();
    },
    stop: function () { return Promise.resolve(); },
    active: function () { return active; },
    onFinal: function (f) { h.f.push(f); return function () {}; },
    onPartial: function (f) { h.p.push(f); return function () {}; },
    onState: function (f) { h.s.push(f); return function () {}; }
  };

  /* backups → Android "save as" picker */
  var downloads = {
    save: function (o) { return window.nativeCall("saveFile", o.filename, String(o.data)); }
  };

  window.claude = {
    use: function (name) {
      if (name === "dictation") return Promise.resolve(N.speechAvailable() ? dictation : null);
      if (name === "downloads") return Promise.resolve(downloads);
      return Promise.resolve(null); // db/user: the app stores notes on the phone
    }
  };
})();
