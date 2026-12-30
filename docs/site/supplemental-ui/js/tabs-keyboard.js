;(function () {
  // The tabs library only handles clicks. The arrow keys, Home and End move to a tab and show it.
  document.querySelectorAll('.tabs .tablist').forEach(function (tablist) {
    tablist.addEventListener('keydown', function (e) {
      var tabs = Array.from(tablist.querySelectorAll('.tab'))
      var current = tabs.indexOf(e.target)
      if (current < 0 || e.altKey || e.ctrlKey || e.metaKey) return
      var next = {
        ArrowRight: (current + 1) % tabs.length,
        ArrowLeft: (current - 1 + tabs.length) % tabs.length,
        Home: 0,
        End: tabs.length - 1,
      }[e.key]
      if (next === undefined) return
      e.preventDefault()
      tabs[next].click()
      tabs[next].focus()
    })
  })
})()
