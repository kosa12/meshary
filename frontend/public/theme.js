// Runs before the page paints so a saved or system dark theme never flashes light. Keep in step with src/lib/theme.ts.
(function () {
  var saved = null
  try { saved = localStorage.getItem('meshary-theme') } catch (e) {}
  var dark = saved === 'dark' || (saved !== 'light' && matchMedia('(prefers-color-scheme: dark)').matches)
  document.documentElement.dataset.theme = dark ? 'dark' : 'light'
})()
