// Brettgeflüster browser glue around the Tinox-UI client (ui.js).
// - keeps the session token in localStorage and sends it with the first WebSocket frame,
// - mirrors the current page path and the colour theme from the server,
// - shrinks pictures before they are uploaded.
(function () {
  "use strict";
  var TOKEN_KEY = "brettgefluester.session";
  var THEME_KEY = "brettgefluester.theme";

  function storedTheme() {
    var t = localStorage.getItem(THEME_KEY);
    if (t === "light" || t === "dark") return t;
    return window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  }
  function applyTheme(t) {
    document.documentElement.setAttribute("data-bg-theme", t);
  }
  applyTheme(storedTheme());

  // The first frame of the Tinox-UI client is the page path; send a small JSON "hello" instead,
  // which carries the stored session token and the preferred theme along.
  var NativeWebSocket = window.WebSocket;
  class BrettSocket extends NativeWebSocket {
    constructor(url, protocols) {
      super(url, protocols);
      this.bgFirst = true;
    }
    send(data) {
      if (this.bgFirst) {
        this.bgFirst = false;
        data = JSON.stringify({
          hello: 1,
          path: String(data || "/"),
          token: localStorage.getItem(TOKEN_KEY) || "",
          theme: storedTheme()
        });
      }
      return super.send(data);
    }
  }
  window.WebSocket = BrettSocket;

  // <bg-bridge path="/spiele" theme="dark" store="set:TOKEN|clear">: state the server wants in the browser.
  class BgBridge extends HTMLElement {
    static get observedAttributes() { return ["path", "theme", "store", "title"]; }
    connectedCallback() {
      window.bgBridge = this;
      ["path", "theme", "store", "title"].forEach(function (a) { this.sync(a); }, this);
    }
    attributeChangedCallback(name) { this.sync(name); }
    sync(name) {
      var v = this.getAttribute(name);
      if (v === null) return;
      if (name === "path" && v && v !== window.location.pathname) {
        history.replaceState(null, "", v);
      } else if (name === "theme" && (v === "light" || v === "dark")) {
        localStorage.setItem(THEME_KEY, v);
        applyTheme(v);
      } else if (name === "store") {
        if (v.indexOf("set:") === 0) localStorage.setItem(TOKEN_KEY, v.substring(4));
        if (v === "clear") localStorage.removeItem(TOKEN_KEY);
      } else if (name === "title" && v) {
        document.title = v;
      }
    }
  }
  customElements.define("bg-bridge", BgBridge);

  // Back and forward buttons: tell the server which page to show.
  window.addEventListener("popstate", function () {
    if (window.bgBridge && window.bgBridge.tinoxSendEvent) {
      window.bgBridge.tinoxSendEvent("nav:" + window.location.pathname);
    }
  });

  // <bg-upload label="Bild hochladen">: picks a picture, scales it down to at most 900 px and sends
  // "width|height|data:image/jpeg;base64,..." to the server.
  class BgUpload extends HTMLElement {
    connectedCallback() {
      if (this.bgReady) return;
      this.bgReady = true;
      var self = this;
      var label = document.createElement("label");
      label.className = "bg-upload-label";
      label.textContent = this.getAttribute("label") || "Bild hochladen";
      var input = document.createElement("input");
      input.type = "file";
      input.accept = "image/jpeg,image/png,image/webp";
      input.addEventListener("change", function () {
        var file = input.files && input.files[0];
        if (!file) return;
        if (file.size > 25 * 1024 * 1024) { alert("Die Datei ist zu groß (höchstens 25 MB)."); return; }
        label.setAttribute("data-busy", "1");
        self.shrink(file, function (payload) {
          label.removeAttribute("data-busy");
          input.value = "";
          if (payload && self.tinoxSendEvent) self.tinoxSendEvent(payload);
        });
      });
      label.appendChild(input);
      this.appendChild(label);
    }
    shrink(file, done) {
      var max = parseInt(this.getAttribute("max") || "900", 10);
      var reader = new FileReader();
      reader.onerror = function () { alert("Die Datei konnte nicht gelesen werden."); done(null); };
      reader.onload = function () {
        var img = new Image();
        img.onerror = function () { alert("Das ist kein gültiges Bild."); done(null); };
        img.onload = function () {
          var scale = Math.min(1, max / Math.max(img.width, img.height));
          var w = Math.max(1, Math.round(img.width * scale));
          var h = Math.max(1, Math.round(img.height * scale));
          var canvas = document.createElement("canvas");
          canvas.width = w;
          canvas.height = h;
          var ctx = canvas.getContext("2d");
          ctx.fillStyle = "#ffffff";
          ctx.fillRect(0, 0, w, h);
          ctx.drawImage(img, 0, 0, w, h);
          done(w + "|" + h + "|" + canvas.toDataURL("image/jpeg", 0.85));
        };
        img.src = reader.result;
      };
      reader.readAsDataURL(file);
    }
  }
  customElements.define("bg-upload", BgUpload);

  // Pressing Enter in the login form submits it: text fields report their value on "change",
  // so trigger that first and click the marked button afterwards.
  document.addEventListener("keydown", function (ev) {
    if (ev.key !== "Enter" || !ev.target || ev.target.tagName !== "INPUT") return;
    var form = ev.target.closest("[id^='bg-form']");
    if (!form) return;
    ev.target.dispatchEvent(new Event("change"));
    var btn = form.querySelector("[id^='bg-submit']");
    if (btn) setTimeout(function () { btn.click(); }, 60);
  });

  // Live search: fields whose id starts with "bg-search" report their value shortly after typing
  // instead of only on blur. While such a field has the focus, value updates from the server are
  // ignored, so an answer to an older keystroke cannot overwrite what was typed since.
  var valueProp = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value");
  function guardLive(el) {
    if (el.bgLive) return;
    el.bgLive = true;
    Object.defineProperty(el, "value", {
      configurable: true,
      get: function () { return valueProp.get.call(this); },
      set: function (v) { if (document.activeElement !== this) valueProp.set.call(this, v); }
    });
  }
  var liveTimer = null;
  document.addEventListener("input", function (ev) {
    var el = ev.target;
    if (!el || el.tagName !== "INPUT" || !el.id || el.id.indexOf("bg-search") !== 0) return;
    guardLive(el);
    clearTimeout(liveTimer);
    liveTimer = setTimeout(function () { el.dispatchEvent(new Event("change")); }, 250);
  });
  document.addEventListener("keydown", function (ev) {
    var el = ev.target;
    if (ev.key !== "Escape" || !el || !el.id || el.id.indexOf("bg-search") !== 0 || !el.value) return;
    el.blur();
    valueProp.set.call(el, "");
    el.dispatchEvent(new Event("change"));
  });
})();
