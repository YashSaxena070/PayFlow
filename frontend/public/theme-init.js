// Applies the saved colour theme before the app renders, so pages never flash the wrong theme.
(function () {
  try {
    var saved = localStorage.getItem('fluxpay.theme');
    var dark = saved === 'dark' || ((saved === null || saved === 'system') && window.matchMedia('(prefers-color-scheme: dark)').matches);
    if (dark) document.documentElement.classList.add('dark');
  } catch (e) {
    /* storage unavailable: keep the light theme */
  }
})();
