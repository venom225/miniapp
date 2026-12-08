/* Replaces https://telegram.org/js/telegram-web-app.js inside the Android app.
 * The app supplies a signed sign-in token (instead of Telegram's initData) and the few native helpers the Mini App uses.
 * The two values below are filled in by MainActivity before the page is shown. */
(function () {
  "use strict";
  var TOKEN = __TOKEN__;
  var USER = __USER__;
  var B = window.AndroidBridge || {};

  function native(name) {
    try {
      var f = B[name];
      if (typeof f === "function") return f.apply(B, Array.prototype.slice.call(arguments, 1));
    } catch (e) { /* the bridge is optional */ }
  }
  function noop() {}

  var listeners = {};
  function emit(name) {
    (listeners[name] || []).slice().forEach(function (f) { try { f(); } catch (e) {} });
  }

  // ---- Back button: Android's back key calls window.__tgBack(); true = the page handled it
  var backHandlers = [];
  var back = {
    isVisible: false,
    show: function () { back.isVisible = true; },
    hide: function () { back.isVisible = false; },
    onClick: function (f) { if (typeof f === "function") backHandlers.push(f); },
    offClick: function (f) { backHandlers = backHandlers.filter(function (x) { return x !== f; }); }
  };
  window.__tgBack = function () {
    if (!back.isVisible || !backHandlers.length) return false;
    backHandlers.slice().forEach(function (f) { try { f(); } catch (e) {} });
    return true;
  };

  var mq = window.matchMedia ? window.matchMedia("(prefers-color-scheme: light)") : null;
  function scheme() { return mq && mq.matches ? "light" : "dark"; }

  var WebApp = {
    initData: TOKEN,
    initDataUnsafe: { user: USER, auth_date: Math.floor(Date.now() / 1000) },
    version: "8.0",
    platform: "android",
    colorScheme: scheme(),
    themeParams: {},
    isExpanded: true,
    isClosingConfirmationEnabled: false,
    viewportHeight: window.innerHeight,
    viewportStableHeight: window.innerHeight,

    ready: noop,
    expand: noop,
    close: function () { native("close"); },
    disableVerticalSwipes: noop,
    enableVerticalSwipes: noop,
    enableClosingConfirmation: noop,
    disableClosingConfirmation: noop,
    isVersionAtLeast: function () { return true; },

    setHeaderColor: function (c) { native("setColors", String(c || "")); },
    setBackgroundColor: noop,
    setBottomBarColor: noop,

    HapticFeedback: {
      impactOccurred: function (k) { native("haptic", String(k || "light")); },
      notificationOccurred: function (k) { native("haptic", String(k || "success")); },
      selectionChanged: function () { native("haptic", "selection"); }
    },
    BackButton: back,

    openLink: function (u) { native("openLink", String(u)); },
    openTelegramLink: function (u) { native("openTelegram", String(u)); },
    showAlert: function (m, cb) { try { window.alert(String(m)); } catch (e) {} if (typeof cb === "function") cb(); },
    requestWriteAccess: function (cb) { if (typeof cb === "function") cb(false); },

    onEvent: function (n, f) { if (typeof f === "function") (listeners[n] = listeners[n] || []).push(f); },
    offEvent: function (n, f) { listeners[n] = (listeners[n] || []).filter(function (x) { return x !== f; }); },
    sendData: noop
  };

  // Anything else the page might call on the Telegram object is a harmless no-op.
  var api = WebApp;
  if (typeof Proxy === "function") {
    api = new Proxy(WebApp, {
      get: function (t, p) {
        if (typeof p === "symbol" || p in t || p === "then" || p === "toJSON") return t[p];
        return noop;
      }
    });
  }
  window.Telegram = { WebApp: api };

  // "activated" = the app came back to the foreground; "themeChanged" = the phone switched light / dark
  document.addEventListener("visibilitychange", function () {
    if (document.visibilityState === "visible") emit("activated");
  });
  if (mq && mq.addEventListener) {
    mq.addEventListener("change", function () { WebApp.colorScheme = scheme(); emit("themeChanged"); });
  }

  // A 401 from the server means the sign-in is gone: the app goes back to its sign-in screen.
  if (typeof window.fetch === "function") {
    var realFetch = window.fetch;
    window.fetch = function (input) {
      var p = realFetch.apply(this, arguments);
      var url = "";
      try { url = typeof input === "string" ? input : (input && input.url) || ""; } catch (e) {}
      if (url.indexOf("/api/") !== -1) {
        p.then(function (res) { if (res && res.status === 401) native("authFailed"); }, noop);
      }
      return p;
    };
  }
})();
