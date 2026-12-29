// The page of the video of a lesson alone: the trainer opens it from OpenChessDB, which leads the
// lesson itself. The way into the room comes after the # of the address, which stays in the browser.
'use strict';

(function () {
  var lang = (navigator.language || 'en').toLowerCase().indexOf('cs') === 0 ? 'cs' : 'en';
  var given = new URLSearchParams(location.hash.replace(/^#/, ''));
  var url = given.get('u'), token = given.get('t'), code = given.get('c') || '';
  document.documentElement.lang = lang;
  document.getElementById('head').textContent = (lang === 'cs' ? 'Video lekce ' : 'Video of the lesson ') + code;
  if (url && token) {
    // the way in is not left in the address, where it would stay in the history of the browser
    try { history.replaceState(null, '', location.pathname); } catch (e) { /* it stays, then */ }
    window.LessonVideo.offer(document.getElementById('video-box'), url, token, lang);
  } else {
    document.getElementById('video-box').textContent = lang === 'cs'
      ? 'Tuto stránku otevírá OpenChessDB tlačítkem Video v lekci.' : 'This page is opened by OpenChessDB, with the button Video of a lesson.';
  }
})();
