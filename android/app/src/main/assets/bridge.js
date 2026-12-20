// Injected by the Android app at document start (only on https://boardgame.subnix.de).
// - hides the web header (the app shows a native top bar and bottom navigation instead),
// - hides in-page notices (the app shows them as snackbars),
// - removes browser feel (tap highlight, text selection on controls),
// - reports page state to the app and offers navigation helpers.
(function () {
  "use strict";
  if (window.__bgApp) return;
  window.__bgApp = true;

  var CSS = [
    "html.bg-app #bg-header { display: none !important; }",
    "html.bg-app .tinox-notification { display: none !important; }",
    "html.bg-app, html.bg-app body { -webkit-tap-highlight-color: transparent; }",
    "html.bg-app body { -webkit-user-select: none; user-select: none; -webkit-touch-callout: none; }",
    "html.bg-app input, html.bg-app textarea, html.bg-app select, html.bg-app [contenteditable] {",
    "  -webkit-user-select: text; user-select: text; -webkit-touch-callout: default; }",
    "html.bg-app #tinox-ui-root { padding-top: 0.75rem; }",
    // Native back arrow replaces the breadcrumb; the native top bar shows the page heading.
    "html.bg-app [id^='bg-crumbs'] { display: none !important; }",
    "html.bg-app #tinox-ui-root > div > span:empty { display: none !important; }",
    "html.bg-app.bg-app-sub [id^='bg-pagehead'] > h2 { display: none !important; }",
    "html.bg-app.bg-app-sub [id^='bg-pagehead']:not(:has([id^='bg-actions'] > *)) { display: none !important; }",
    "html.bg-app #tinox-ui-root:empty::before { content: \"\"; }",
    "html.bg-app a, html.bg-app button { -webkit-touch-callout: none; }",
    // Until the server ships the scoped login rule: inputs must not get the login box margin.
    "html.bg-app input[id^='bg-login'] { margin: 0 !important; max-width: none !important; }"
  ].join("\n");

  function install() {
    var html = document.documentElement;
    if (!html) return false;
    html.classList.add("bg-app");
    if (!document.getElementById("bg-app-css")) {
      var style = document.createElement("style");
      style.id = "bg-app-css";
      style.textContent = CSS;
      (document.head || html).appendChild(style);
    }
    return true;
  }
  if (!install()) document.addEventListener("readystatechange", install);

  function post(msg) {
    try { window.BgAndroid.postMessage(JSON.stringify(msg)); } catch (e) { /* not in the app */ }
  }

  function noticeKind(el) {
    var c = el.className || "";
    if (c.indexOf("error") >= 0 || c.indexOf("danger") >= 0) return "error";
    if (c.indexOf("success") >= 0) return "success";
    return "info";
  }

  function state() {
    var root = document.getElementById("tinox-ui-root");
    var profile = document.querySelector("#bg-usernav a");
    var notes = [];
    document.querySelectorAll(".tinox-notification").forEach(function (n) {
      var text = (n.textContent || "").trim();
      if (text) notes.push({ text: text, kind: noticeKind(n) });
    });
    return {
      type: "state",
      path: window.location.pathname,
      title: document.title || "",
      heading: heading(),
      theme: document.documentElement.getAttribute("data-bg-theme") || "light",
      signedIn: !!document.getElementById("bg-header"),
      admin: !!document.querySelector("[id='bg-nav-users'], [id='bg-nav-active-users']"),
      user: profile ? (profile.textContent || "").replace(/^\W+/, "").trim() : "",
      status: root ? (root.getAttribute("data-tinox-ui-status") || "") : "",
      ready: !!(root && root.children.length > 0),
      loginPage: !!(document.getElementById("bg-login-name") && document.getElementById("bg-login-password")),
      modal: Array.prototype.some.call(document.querySelectorAll(".tinox-dialog-backdrop"), function (b) {
        return b.getClientRects().length > 0;   // hidden dialogs stay in the DOM
      }),
      notes: notes
    };
  }

  function heading() {
    var h = document.querySelector("[id^='bg-pagehead'] > h2");
    return h ? (h.textContent || "").trim() : "";
  }

  var last = "";
  var timer = null;
  function report() {
    timer = null;
    document.documentElement.classList.toggle("bg-app-sub", window.location.pathname !== "/");
    var s = JSON.stringify(state());
    if (s !== last) {
      last = s;
      post(JSON.parse(s));
    }
  }
  function schedule() {
    if (!timer) timer = setTimeout(report, 40);
  }

  // The web app mirrors its page path with history.replaceState.
  ["replaceState", "pushState"].forEach(function (name) {
    var original = history[name];
    history[name] = function () {
      var r = original.apply(this, arguments);
      schedule();
      return r;
    };
  });

  function observe() {
    new MutationObserver(schedule).observe(document.documentElement, {
      subtree: true, childList: true, attributes: true, characterData: true,
      attributeFilter: ["data-bg-theme", "data-tinox-ui-status", "class", "id"]
    });
    schedule();
  }
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", observe);
  } else {
    observe();
  }

  // Helpers called by the app.
  window.__bgNav = function (path) {
    window.scrollTo(0, 0);
    if (window.location.pathname === path) return;
    history.replaceState(null, "", path);
    window.dispatchEvent(new PopStateEvent("popstate"));
  };
  window.__bgClick = function (selector) {
    var el = document.querySelector(selector);
    if (el) el.click();
    return !!el;
  };
  // Closes an open web dialog like its × / "Abbrechen" button would (for the system back gesture).
  window.__bgCloseModal = function () {
    var box = Array.prototype.filter.call(document.querySelectorAll(".tinox-dialog-box"), function (b) {
      return b.getClientRects().length > 0;
    })[0];
    if (!box) return false;
    var buttons = Array.prototype.slice.call(box.querySelectorAll("button"));
    var close = buttons.filter(function (b) { return (b.textContent || "").trim() === "×"; })[0]
      || buttons.filter(function (b) { return (b.textContent || "").trim() === "Abbrechen"; })[0];
    if (close) close.click();
    return !!close;
  };
  // Sign-in form: hand the entered sign-in to the app when it is submitted (button or Enter, which
  // clicks the button), so the app can offer biometric sign-in once it succeeded.
  document.addEventListener("click", function (e) {
    var btn = e.target && e.target.closest && e.target.closest("[id^='bg-form-login'] [id^='bg-submit']");
    if (!btn) return;
    var user = document.getElementById("bg-login-name");
    var pass = document.getElementById("bg-login-password");
    if (user && pass && user.value && pass.value) post({ type: "login", user: user.value, pass: pass.value });
  }, true);

  // Fills in the sign-in form (after a biometric check in the app) and submits it.
  window.__bgFillLogin = function (user, pass) {
    var name = document.getElementById("bg-login-name");
    var pw = document.getElementById("bg-login-password");
    var form = name && name.closest("[id^='bg-form']");
    var btn = form && form.querySelector("[id^='bg-submit']");
    if (!name || !pw || !btn) return false;
    [[name, user], [pw, pass]].forEach(function (f) {
      f[0].value = f[1];
      f[0].dispatchEvent(new Event("input", { bubbles: true }));
      f[0].dispatchEvent(new Event("change", { bubbles: true }));
    });
    setTimeout(function () { btn.click(); }, 60);
    return true;
  };

  // Remember which upload field opened the file chooser; sessionStorage survives the reload/re-render
  // that happens when the live connection was lost while the camera or picker was open.
  document.addEventListener("click", function (e) {
    var up = e.target && e.target.closest && e.target.closest("bg-upload");
    if (!up) return;
    var all = Array.prototype.slice.call(document.querySelectorAll("bg-upload"));
    sessionStorage.setItem("bgUploadIndex", String(all.indexOf(up)));
    sessionStorage.setItem("bgUploadPath", window.location.pathname);
  }, true);

  // The app hands over the picked image (base64) once the page is live; it then goes through the
  // normal upload field as if it had been chosen there. Returns "ok", "wait" or "gone".
  window.__bgUpload = function (b64, mime, name) {
    var root = document.getElementById("tinox-ui-root");
    if (!root || root.getAttribute("data-tinox-ui-status") !== "connected") return "wait";
    if ((sessionStorage.getItem("bgUploadPath") || window.location.pathname) !== window.location.pathname) return "gone";
    var all = document.querySelectorAll("bg-upload");
    var up = all[parseInt(sessionStorage.getItem("bgUploadIndex") || "0", 10)] || all[0];
    var input = up && up.querySelector("input[type=file]");
    if (!input) return "wait";
    var bin = atob(b64);
    var bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    var dt = new DataTransfer();
    dt.items.add(new File([bytes], name, { type: mime }));
    input.files = dt.files;
    input.dispatchEvent(new Event("change", { bubbles: true }));
    return "ok";
  };

  window.__bgState = function () {
    last = "";
    report();
  };
})();
