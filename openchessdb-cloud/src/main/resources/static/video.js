// The video of a lesson: the people of its room on a LiveKit server, each in a tile, with a
// microphone and a camera to switch on. Used by the page of a lesson and by the page of the
// video alone, which the trainer opens from OpenChessDB.
'use strict';

(function () {
  var TEXTS = {
    en: {
      join: 'Join the video', connecting: 'Connecting to the video…', leave: 'Leave the video', left: 'You left the video.',
      mic: 'Microphone', cam: 'Camera', sound: 'Switch the sound on', you: 'you',
      failed: 'The video could not be joined: {0}', denied: 'The browser did not allow it: {0}',
      watch: 'In this lesson you watch and listen; only the trainer is seen and heard.', gone: 'The video ended.',
      silent: 'the video server does not answer'
    },
    cs: {
      join: 'Připojit se k videu', connecting: 'Připojování k videu…', leave: 'Opustit video', left: 'Opustili jste video.',
      mic: 'Mikrofon', cam: 'Kamera', sound: 'Zapnout zvuk', you: 'vy',
      failed: 'K videu se nepodařilo připojit: {0}', denied: 'Prohlížeč to nedovolil: {0}',
      watch: 'V této lekci se díváte a posloucháte; vidět a slyšet je jen trenér.', gone: 'Video skončilo.',
      silent: 'video server neodpovídá'
    },
    de: {
      join: 'Dem Video beitreten', connecting: 'Verbindung zum Video wird hergestellt…', leave: 'Video verlassen', left: 'Sie haben das Video verlassen.',
      mic: 'Mikrofon', cam: 'Kamera', sound: 'Ton einschalten', you: 'Sie',
      failed: 'Dem Video konnte nicht beigetreten werden: {0}', denied: 'Der Browser hat es nicht erlaubt: {0}',
      watch: 'In diesem Unterricht sehen und hören Sie zu; zu sehen und zu hören ist nur der Trainer.', gone: 'Das Video ist beendet.',
      silent: 'der Videoserver antwortet nicht'
    }
  };
  var loading = null;
  /** So long a video server is waited for. */
  var WAIT_MILLIS = 20000;

  /** The library of LiveKit, fetched when somebody first joins a video. */
  function library() {
    if (window.LivekitClient) { return Promise.resolve(window.LivekitClient); }
    if (!loading) {
      loading = new Promise(function (ok, fail) {
        var script = document.createElement('script');
        script.src = 'livekit-client.umd.js';
        script.onload = function () { ok(window.LivekitClient); };
        script.onerror = function () { loading = null; fail(new Error('livekit-client.umd.js')); };
        document.head.appendChild(script);
      });
    }
    return loading;
  }

  /** Where the LiveKit server is: an address as it is, or a path beside this page. */
  function address(url, page) {
    if (/^(wss?|https?):/i.test(url)) { return url.replace(/^http/i, 'ws'); }
    var there = new URL(url, page || location.href);
    there.protocol = there.protocol === 'https:' ? 'wss:' : 'ws:';
    there.hash = '';
    there.search = '';
    return there.toString();
  }

  function element(kind, className, text) {
    var made = document.createElement(kind);
    if (className) { made.className = className; }
    if (text) { made.textContent = text; }
    return made;
  }

  /**
   * Offers the video in the box: a button to join it, then the people and the switches. Offered
   * again - the lesson was joined anew - a video that is on goes on, with the newer way in kept
   * for the next time. With renew - a function that asks for a new way in, which comes offered
   * again - a new one is asked for whenever the video is joined.
   */
  function offer(box, url, token, lang, renew) {
    var T = TEXTS[lang] || TEXTS.en;
    function text(key, value) { return T[key].replace('{0}', value === undefined ? '' : value); }
    var state = box.lessonVideo;
    if (state) {
      state.url = url;
      state.token = token;
      if (state.fresh) { state.fresh(); }
      return;
    }
    state = box.lessonVideo = { url: url, token: token, room: null };
    var tiles = element('div', 'video-tiles'), note = element('p', 'video-note'), bar = element('div', 'video-bar');
    note.setAttribute('role', 'status');
    while (box.firstChild) { box.removeChild(box.firstChild); }
    box.appendChild(tiles);
    box.appendChild(note);
    box.appendChild(bar);

    function button(label, quiet, action) {
      var made = element('button', 'button' + (quiet ? ' quiet' : ''), label);
      made.type = 'button';
      made.addEventListener('click', action);
      bar.appendChild(made);
      return made;
    }

    function tileOf(participant, local) {
      var tile = tiles.querySelector('[data-who="' + CSS.escape(participant.identity) + '"]');
      if (!tile) {
        tile = element('div', 'video-tile novideo');
        tile.setAttribute('data-who', participant.identity);
        tile.appendChild(element('span', 'video-name', (participant.name || participant.identity) + (local ? ' (' + T.you + ')' : '')));
        tiles.appendChild(tile);
      }
      return tile;
    }

    function show(track, participant, local) {
      var tile = tileOf(participant, local), media = track.attach();
      if (track.kind === 'video') {
        media.playsInline = true;
        media.muted = true;
        tile.insertBefore(media, tile.firstChild);
        tile.classList.remove('novideo');
      } else if (!local) {
        media.hidden = true;
        tile.appendChild(media);
      }
    }

    function hide(track, participant) {
      track.detach().forEach(function (media) { media.remove(); });
      var tile = participant && tiles.querySelector('[data-who="' + CSS.escape(participant.identity) + '"]');
      if (tile && track.kind === 'video') { tile.classList.add('novideo'); }
    }

    function idle(message) {
      state.room = null;
      while (tiles.firstChild) { tiles.removeChild(tiles.firstChild); }
      while (bar.firstChild) { bar.removeChild(bar.firstChild); }
      note.textContent = message || '';
      button(T.join, false, join);
    }

    function controls(LK, room) {
      while (bar.firstChild) { bar.removeChild(bar.firstChild); }
      var me = room.localParticipant, allowed = !me.permissions || me.permissions.canPublish !== false;
      if (allowed) {
        var mic = button(T.mic, true, function () { flip(mic, 'setMicrophoneEnabled', me.isMicrophoneEnabled); });
        var cam = button(T.cam, true, function () { flip(cam, 'setCameraEnabled', me.isCameraEnabled); });
        mic.setAttribute('aria-pressed', 'false');
        cam.setAttribute('aria-pressed', 'false');
      } else {
        note.textContent = T.watch;
      }
      var sound = button(T.sound, false, function () { room.startAudio().then(function () { sound.hidden = true; }); });
      sound.hidden = room.canPlaybackAudio;
      room.on(LK.RoomEvent.AudioPlaybackStatusChanged, function () { sound.hidden = room.canPlaybackAudio; });
      button(T.leave, true, function () { state.left = true; room.disconnect(); });

      function flip(which, method, on) {
        which.disabled = true;
        me[method](!on).then(function () {
          which.setAttribute('aria-pressed', !on ? 'true' : 'false');
          note.textContent = '';
        }, function (problem) {
          note.textContent = text('denied', problem && problem.message || problem);
        }).then(function () { which.disabled = false; });
      }
    }

    function join() {
      var joined = false;
      state.left = false;
      while (bar.firstChild) { bar.removeChild(bar.firstChild); }
      note.textContent = T.connecting;
      // a way in is good for a short time only: a new one is asked for, where there is whom to ask
      var fresh = !renew ? Promise.resolve() : new Promise(function (ok) {
        state.fresh = ok;
        setTimeout(ok, 4000);
        renew();
      });
      fresh.then(function () { state.fresh = null; return library(); }).then(function (LK) {
        var room = new LK.Room({ adaptiveStream: true, dynacast: true }), E = LK.RoomEvent;
        state.room = room;
        room.on(E.TrackSubscribed, function (track, publication, participant) { show(track, participant, false); });
        room.on(E.TrackUnsubscribed, function (track, publication, participant) { hide(track, participant); });
        room.on(E.TrackMuted, function (publication, participant) {
          if (publication.kind === 'video') { tileOf(participant, participant === room.localParticipant).classList.add('novideo'); }
        });
        room.on(E.TrackUnmuted, function (publication, participant) {
          if (publication.kind === 'video') { tileOf(participant, participant === room.localParticipant).classList.remove('novideo'); }
        });
        room.on(E.LocalTrackPublished, function (publication) {
          if (publication.track && publication.kind === 'video') { show(publication.track, room.localParticipant, true); }
        });
        room.on(E.LocalTrackUnpublished, function (publication) {
          if (publication.track) { hide(publication.track, room.localParticipant); }
        });
        room.on(E.ParticipantConnected, function (participant) { tileOf(participant, false); });
        room.on(E.ParticipantDisconnected, function (participant) {
          var tile = tiles.querySelector('[data-who="' + CSS.escape(participant.identity) + '"]');
          if (tile) { tile.remove(); }
        });
        room.on(E.ActiveSpeakersChanged, function (speakers) {
          var loud = {};
          speakers.forEach(function (one) { loud[one.identity] = true; });
          Array.prototype.forEach.call(tiles.children, function (tile) {
            tile.classList.toggle('speaking', !!loud[tile.getAttribute('data-who')]);
          });
        });
        room.on(E.Disconnected, function () {
          if (state.room === room && joined) { idle(state.left ? T.left : T.gone); }
        });
        // the library tries on and on by itself: a server that does not answer is given up here
        var waited = new Promise(function (ok, fail) { setTimeout(function () { fail(new Error(T.silent)); }, WAIT_MILLIS); });
        return Promise.race([room.connect(address(state.url), state.token), waited]).then(function () {
          joined = true;
          note.textContent = '';
          tileOf(room.localParticipant, true);
          room.remoteParticipants.forEach(function (participant) { tileOf(participant, false); });
          controls(LK, room);
        });
      }).then(null, function (problem) {
        var room = state.room;
        state.room = null;
        if (room) { try { room.disconnect(); } catch (e) { /* never joined */ } }
        idle(text('failed', problem && problem.message || problem));
      });
    }

    idle('');
  }

  /** The lesson is over: leaves the video of the box, if it is on, and offers it no more. */
  function leave(box) {
    var state = box && box.lessonVideo;
    if (state) {
      var room = state.room;
      state.room = null;
      if (room) { room.disconnect(); }
      box.lessonVideo = null;
      while (box.firstChild) { box.removeChild(box.firstChild); }
    }
  }

  var api = { offer: offer, leave: leave, address: address };
  if (typeof module !== 'undefined') { module.exports = api; }
  if (typeof window !== 'undefined') { window.LessonVideo = api; }
})();
