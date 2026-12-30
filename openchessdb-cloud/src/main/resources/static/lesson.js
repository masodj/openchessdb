// The page of one who follows a lesson of OpenChessDB in a browser: the trainer's board, the game
// with its variations, the people and the talk. One who follows may look around the game and try
// moves of their own, and come back to the lesson. The rules of chess are those of chess.js.
'use strict';

var TEXTS = {
  en: {
    title: 'Join a lesson', lead: 'leads the lesson',
    about: 'Follow a lesson on a shared board. Enter the code your trainer gave you.',
    code: 'Code of the lesson', name: 'Your name', go: 'Join', say: 'Send', video: 'Open the video of the lesson',
    connecting: 'Connecting…', head: 'Lesson {0}', waiting: 'The connection broke; trying again…',
    over: 'The trainer ended the lesson.', nolesson: 'There is no lesson with this code.', full: 'The lesson is full.',
    busy: 'Too many lessons now. Try again later.', lost: 'The connection to the lesson is gone.', notyet: 'The trainer has not shown a board yet.',
    hand: 'Raise a hand', handTip: 'Asks the trainer for the word: with it you make moves on the board of the lesson',
    word: 'Lesson {0} – you have the word: make a move', hasHand: 'has a hand up', hasWord: 'has the word',
    asked: 'Lesson {0} – the trainer asks: find the move and play it', answered: 'Your answer: {0} (another move changes it)',
    hasAnswered: 'has answered', kicked: 'The trainer sent you away from the lesson.',
    locked: 'The lesson is locked: its trainer lets nobody else in.',
    back: 'Back to the lesson', away: 'You are looking at another position than the trainer shows.',
    download: 'Download PGN', downloadTip: 'Saves the game of the lesson as the trainer has it now, with its variations and comments',
    own: 'Your moves:', moveTip: 'Click to see the position; the arrow keys go through the game'
  },
  cs: {
    title: 'Připojit se k lekci', lead: 'vede lekci',
    about: 'Sledujte lekci na sdílené šachovnici. Zadejte kód, který vám dal trenér.',
    code: 'Kód lekce', name: 'Vaše jméno', go: 'Připojit se', say: 'Odeslat', video: 'Otevřít video lekce',
    connecting: 'Připojování…', head: 'Lekce {0}', waiting: 'Spojení se přerušilo; zkouším to znovu…',
    over: 'Trenér lekci ukončil.', nolesson: 'Lekce s tímto kódem neexistuje.', full: 'Lekce je plná.',
    busy: 'Právě běží příliš mnoho lekcí. Zkuste to později.', lost: 'Spojení s lekcí se ztratilo.', notyet: 'Trenér zatím neukázal šachovnici.',
    hand: 'Hlásím se', handTip: 'Požádá trenéra o slovo: s ním táhnete na šachovnici lekce',
    word: 'Lekce {0} – máte slovo: táhněte', hasHand: 'hlásí se', hasWord: 'má slovo',
    asked: 'Lekce {0} – trenér se ptá: najděte tah a zahrajte ho', answered: 'Vaše odpověď: {0} (jiným tahem ji změníte)',
    hasAnswered: 'odpověděl(a)', kicked: 'Trenér vás z lekce vyřadil.',
    locked: 'Lekce je zamčená: trenér do ní už nikoho nepouští.',
    back: 'Zpět k lekci', away: 'Díváte se na jinou pozici, než ukazuje trenér.',
    download: 'Stáhnout PGN', downloadTip: 'Uloží partii lekce tak, jak ji má teď trenér, s variantami a komentáři',
    own: 'Vaše tahy:', moveTip: 'Kliknutím zobrazíte pozici; šipkami na klávesnici procházíte partii'
  },
  de: {
    title: 'Am Unterricht teilnehmen', lead: 'leitet den Unterricht',
    about: 'Folgen Sie einem Unterricht auf einem gemeinsamen Brett. Geben Sie den Code ein, den Sie von Ihrem Trainer erhalten haben.',
    code: 'Code des Unterrichts', name: 'Ihr Name', go: 'Teilnehmen', say: 'Senden', video: 'Video des Unterrichts öffnen',
    connecting: 'Verbindung wird hergestellt…', head: 'Unterricht {0}', waiting: 'Die Verbindung wurde unterbrochen; neuer Versuch…',
    over: 'Der Trainer hat den Unterricht beendet.', nolesson: 'Es gibt keinen Unterricht mit diesem Code.', full: 'Der Unterricht ist voll.',
    busy: 'Im Moment laufen zu viele Unterrichte. Versuchen Sie es später noch einmal.', lost: 'Die Verbindung zum Unterricht ist verloren gegangen.', notyet: 'Der Trainer hat noch kein Brett gezeigt.',
    hand: 'Hand heben', handTip: 'Bittet den Trainer um das Wort: Damit ziehen Sie auf dem Brett des Unterrichts',
    word: 'Unterricht {0} – Sie haben das Wort: Machen Sie einen Zug', hasHand: 'meldet sich', hasWord: 'hat das Wort',
    asked: 'Unterricht {0} – der Trainer fragt: Finden Sie den Zug und spielen Sie ihn', answered: 'Ihre Antwort: {0} (ein anderer Zug ändert sie)',
    hasAnswered: 'hat geantwortet', kicked: 'Der Trainer hat Sie aus dem Unterricht entfernt.',
    locked: 'Der Unterricht ist gesperrt: Der Trainer lässt niemanden mehr hinein.',
    back: 'Zurück zum Unterricht', away: 'Sie sehen eine andere Stellung als die, die der Trainer zeigt.',
    download: 'PGN herunterladen', downloadTip: 'Speichert die Partie des Unterrichts so, wie der Trainer sie jetzt hat, mit Varianten und Kommentaren',
    own: 'Ihre Züge:', moveTip: 'Klicken, um die Stellung zu sehen; mit den Pfeiltasten gehen Sie durch die Partie'
  }
};

/** The language of the page: that of the browser if the page has it, English otherwise. */
function languageOf(wanted, texts) {
  var two = String(wanted || '').toLowerCase().substring(0, 2);
  return Object.prototype.hasOwnProperty.call(texts, two) ? two : 'en';
}
var ARROW_COLOURS = { G: '#15781b', R: '#c81e1e', Y: '#e6c800', B: '#006ec8' };

/** The pieces of a FEN by square, a8 first: '' for an empty square, the letter of the piece otherwise. */
function squaresOf(fen) {
  var squares = [], rows = String(fen).split(' ')[0].split('/');
  for (var r = 0; r < 8; r++) {
    var row = rows[r] || '';
    for (var i = 0; i < row.length; i++) {
      var c = row.charAt(i);
      if (c >= '1' && c <= '8') {
        for (var n = 0; n < Number(c); n++) { squares.push(''); }
      } else {
        squares.push(c);
      }
    }
    while (squares.length < 8 * (r + 1)) { squares.push(''); }
    squares.length = 8 * (r + 1);
  }
  return squares;
}

/** The place of a square like "e4" among the 64, a8 first; -1 if it is none. */
function indexOf(square) {
  var file = square.charCodeAt(0) - 97, rank = square.charCodeAt(1) - 49;
  return file >= 0 && file < 8 && rank >= 0 && rank < 8 ? (7 - rank) * 8 + file : -1;
}

/** The name of a square by its place among the 64, a8 first. */
function nameOf(index) {
  return String.fromCharCode(97 + (index & 7)) + (8 - (index >> 3));
}

/**
 * Who is who, from what the service says of the seats: the own number, then number:what for
 * everybody as the people stand - t leads the lesson, h has a hand up, w has the word.
 */
function seatsOf(rest) {
  var words = rest.split(' '), seats = [];
  for (var i = 1; i < words.length; i++) {
    var colon = words[i].indexOf(':'), what = colon < 0 ? '' : words[i].substring(colon + 1);
    seats.push({ id: Number(colon < 0 ? words[i] : words[i].substring(0, colon)),
      trainer: what.indexOf('t') >= 0, hand: what.indexOf('h') >= 0, word: what.indexOf('w') >= 0, answered: what.indexOf('a') >= 0 });
  }
  return { me: Number(words[0]), seats: seats };
}

/** A message of the service as its word and the rest. */
function parts(message) {
  var space = message.indexOf(' ');
  return space < 0 ? [message, ''] : [message.substring(0, space), message.substring(space + 1)];
}

/** The address of the service's WebSocket for the address of the page. */
function socketAddress(location) {
  var path = location.pathname.substring(0, location.pathname.lastIndexOf('/') + 1);
  return (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + path + 'ws';
}

var START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
var NAGS = { 1: '!', 2: '?', 3: '!!', 4: '??', 5: '!?', 6: '?!', 10: '=', 13: '\u221e', 14: '\u2a72', 15: '\u2a71', 16: '\u00b1', 17: '\u2213',
  18: '+\u2212', 19: '\u2212+' };

/**
 * A PGN in pieces: its tags, and what its moves are written with, in their order - {m: a move},
 * {c: a comment}, {n: the number of a sign like $1}, {p: '(' or ')'}. Move numbers and the result
 * are left out.
 */
function pgnParts(pgn) {
  var tags = {}, tokens = [], text = String(pgn), tag = /\s*\[([A-Za-z0-9_]+)\s+"((?:[^"\\]|\\.)*)"\]/y, at = 0, found;
  while ((tag.lastIndex = at, found = tag.exec(text))) {
    tags[found[1]] = found[2].replace(/\\(.)/g, '$1');
    at = tag.lastIndex;
  }
  var word = /[^\s(){};$]+/y, sign = /\$(\d+)/y;
  while (at < text.length) {
    var c = text.charAt(at), end;
    if (c === '{') {
      end = text.indexOf('}', at);
      end = end < 0 ? text.length : end;
      tokens.push({ c: text.substring(at + 1, end).replace(/\s+/g, ' ').trim() });
      at = end + 1;
    } else if (c === ';') {
      end = text.indexOf('\n', at);
      at = end < 0 ? text.length : end;
    } else if (c === '(' || c === ')') {
      tokens.push({ p: c });
      at++;
    } else if (c === '$') {
      sign.lastIndex = at;
      found = sign.exec(text);
      if (found) { tokens.push({ n: Number(found[1]) }); }
      at = found ? sign.lastIndex : at + 1;
    } else if ((word.lastIndex = at, found = word.exec(text))) {
      at = word.lastIndex;
      var move = found[0].replace(/^\d+\.*/, '').replace(/^\.+/, '');
      if (move && !/^(1-0|0-1|1\/2-1\/2|\*)$/.test(found[0])) { tokens.push({ m: move }); }
    } else {
      at++;
    }
  }
  return { tags: tags, tokens: tokens };
}

/**
 * What is said of a game above its moves, from the tags of its PGN: who plays, with the ratings,
 * and where, when and how it ended. Tags that say nothing ("?", "*") are left out.
 */
function headOf(tags) {
  function tag(name) {
    var value = String(tags[name] || '').trim();
    return /^[?*.\-\s]*$/.test(value) ? '' : value;
  }
  function player(name, elo) {
    return tag(name) + (tag(name) && /^\d+$/.test(tag(elo)) && tag(elo) !== '0' ? ' (' + tag(elo) + ')' : '');
  }
  var white = player('White', 'WhiteElo'), black = player('Black', 'BlackElo');
  var date = tag('Date').replace(/(\.\?\?)+$/, ''), round = tag('Round');
  var event = [tag('Event'), tag('Site')].filter(function (one, i, all) { return one && all.indexOf(one) === i; }).join(', ');
  var info = [event + (event && round ? ' (' + round + ')' : ''), date, tag('Result'), tag('ECO'), tag('Opening')]
    .filter(function (one) { return one; });
  return { title: white || black ? (white || '?') + ' \u2013 ' + (black || '?') : '', info: info.join(' \u00b7 ') };
}

/** A name for the file of a game: who plays and the year, or the given one if nobody is named; nothing a file system minds. */
function fileOf(tags, otherwise) {
  function word(name) {
    var value = String(tags[name] || '').split(',')[0].normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^A-Za-z0-9]+/g, '');
    return value;
  }
  var names = [word('White'), word('Black')].filter(function (one) { return one; });
  var year = (/^\d{4}/.exec(String(tags.Date || '')) || [''])[0];
  return (names.length ? names.concat(year ? [year] : []).join('-') : otherwise).substring(0, 80) + '.pgn';
}

/** The arrows and coloured squares that a comment of a PGN carries, as the lesson writes them: "Gd4", "Re2e4". */
function marksOf(comment) {
  var marks = [], command = /\[%c[sa]l\s+([^\]]*)\]/g, found;
  while ((found = command.exec(String(comment || '')))) {
    found[1].split(',').forEach(function (mark) {
      mark = mark.trim();
      if (/^[A-Z][a-h][1-8]([a-h][1-8])?$/.test(mark)) { marks.push(mark); }
    });
  }
  return marks;
}

/** A comment of a PGN as it is read: without what is written into it for programs. */
function plain(comment) {
  return String(comment || '').replace(/\[%[^\]]*\]/g, '').replace(/\s+/g, ' ').trim();
}

/**
 * The game of a PGN as a tree, with its variations: every move knows the move before it, the
 * moves that follow - the first is the main one - and the position after it. Chess is the class
 * of chess.js that knows the rules. A line with a move that cannot be played ends before it.
 */
function treeOf(pgn, Chess) {
  var read = pgnParts(pgn);
  var root = { id: 0, parent: null, children: [], san: '', suffix: '', nags: [], comment: '', before: '', last: '',
    fen: read.tags.FEN || START };
  var nodes = [root], at = root, stack = [], fresh = true, before = '', skip = 0;
  new Chess(root.fen); // a position that is none is said so here
  read.tokens.forEach(function (token) {
    if (skip > 0) { // inside a line that ended early: to its closing bracket
      if (token.p === '(') { skip++; }
      if (token.p === ')' && --skip === 0 && stack.length) { at = stack.pop(); fresh = false; }
      return;
    }
    if (token.p === '(') {
      stack.push(at);
      if (!at.parent) { skip = 1; return; } // a variation to no move
      at = at.parent;
      fresh = true;
      before = '';
    } else if (token.p === ')') {
      if (stack.length) { at = stack.pop(); }
      fresh = false;
      before = '';
    } else if (token.c !== undefined) {
      if (fresh && at === root && !stack.length) { root.comment = (root.comment + ' ' + token.c).trim(); }
      else if (fresh) { before = (before + ' ' + token.c).trim(); }
      else { at.comment = (at.comment + ' ' + token.c).trim(); }
    } else if (token.n !== undefined) {
      if (!fresh && at !== root) { at.nags.push(token.n); }
    } else {
      var suffix = (/[!?]+$/.exec(token.m) || [''])[0], game, played;
      try {
        game = new Chess(at.fen);
        played = game.move(token.m.substring(0, token.m.length - suffix.length));
      } catch (e) {
        played = null;
      }
      if (!played) {
        skip = 1; // the rest of this line is not read; of the main line, the rest of the game
        if (!stack.length) { skip = Infinity; }
        return;
      }
      var node = { id: nodes.length, parent: at, children: [], san: played.san, suffix: suffix, nags: [], comment: '', before: before,
        last: played.from && played.to ? played.from + played.to : '', fen: game.fen() };
      at.children.push(node);
      nodes.push(node);
      at = node;
      fresh = false;
      before = '';
    }
  });
  return { pgn: pgn, root: root, nodes: nodes, tags: read.tags };
}

/** The move of a tree that the way leads to - at every move, which of those that follow; null if it leads nowhere. */
function nodeAt(tree, path) {
  var node = tree.root;
  for (var i = 0; node && i < (path || []).length; i++) {
    node = node.children[path[i]];
  }
  return node || null;
}

/** The moves that lead to a move of a tree, as they are written. */
function movesTo(node) {
  var moves = [];
  for (var n = node; n.parent; n = n.parent) {
    moves.unshift(n.san);
  }
  return moves;
}

/** The move of a tree that the moves lead to; null if the tree does not have them. Which of the moves that follow one it is may differ from tree to tree. */
function nodeByMoves(tree, moves) {
  var node = tree.root;
  for (var i = 0; node && i < moves.length; i++) {
    var next = null;
    for (var j = 0; j < node.children.length && !next; j++) {
      if (node.children[j].san === moves[i]) { next = node.children[j]; }
    }
    node = next;
  }
  return node || null;
}

/** The way to a move of a tree. */
function pathOf(node) {
  var path = [];
  for (var n = node; n.parent; n = n.parent) {
    path.unshift(n.parent.children.indexOf(n));
  }
  return path;
}

/** The number a move is written with after the position of the FEN: "12." for White, "12..." for Black. */
function numberAfter(fen) {
  var fields = String(fen).split(' ');
  return (fields[5] || '1') + (fields[1] === 'b' ? '...' : '.');
}

if (typeof module !== 'undefined') {
  module.exports = { movesTo: movesTo, nodeByMoves: nodeByMoves, squaresOf: squaresOf, indexOf: indexOf, nameOf: nameOf, seatsOf: seatsOf, parts: parts, socketAddress: socketAddress,
    TEXTS: TEXTS, languageOf: languageOf, pgnParts: pgnParts, headOf: headOf, fileOf: fileOf, marksOf: marksOf, plain: plain, treeOf: treeOf, nodeAt: nodeAt, pathOf: pathOf, numberAfter: numberAfter };
}

if (typeof document !== 'undefined') {
  (function () {
    var lang = languageOf(navigator.language, TEXTS);
    var T = TEXTS[lang];
    document.documentElement.lang = lang;
    var $ = function (id) { return document.getElementById(id); };
    function text(key, value) { return T[key].replace('{0}', value === undefined ? '' : value); }

    $('enter-title').textContent = T.title;
    $('enter-about').textContent = T.about;
    $('label-code').textContent = T.code;
    $('label-name').textContent = T.name;
    $('enter-go').textContent = T.go;
    $('say-go').textContent = T.say;
    $('hand').textContent = T.hand;
    $('hand').title = T.handTip;
    $('back').textContent = T.back;
    $('download').textContent = T.download;
    $('download').title = T.downloadTip;
    $('away-note').textContent = T.away;
    $('video').textContent = T.video;
    $('code').value = decodeURIComponent(location.search.replace(/^\?/, '')).replace(/[^A-Za-z0-9]/g, '').toUpperCase().substring(0, 12);
    try { $('name').value = localStorage.getItem('openchessdb.lesson.name') || ''; } catch (e) { /* no storage: the name is asked every time */ }

    var socket = null, code = '', name = '', joined = false, over = false, attempt = 0;
    var pass = ''; // what to come back with after a broken connection, also into a lesson locked meanwhile
    // who is in the lesson, the trainer's board as it came last, and the rules of chess for the moves on the board
    var names = [], who = { me: 0, seats: [] }, mine = false, shown = null, rules = null, game = null, picked = -1, targets = {};
    // the game as a tree and the trainer's move in it; null while the rules are not there, or the game is not understood
    var tree = null, lead = null;
    // where this one looks: at the trainer's board, or at a move of their own choice with moves of their own after it
    var following = true, spot = null, own = [];
    // the trainer's question: whether everybody is asked for a move, and what was answered here
    var asking = false, answer = '';

    function mySeat() {
      for (var i = 0; i < who.seats.length; i++) {
        if (who.seats[i].id === who.me) { return who.seats[i]; }
      }
      return null;
    }

    function showPeople() {
      var list = $('people');
      while (list.firstChild) { list.removeChild(list.firstChild); }
      names.forEach(function (one, i) {
        var item = document.createElement('li'), seat = who.seats.length === names.length ? who.seats[i] : null;
        if (one.charAt(0) === '*') { item.className = 'trainer'; item.title = T.lead; item.textContent = '\u2605 ' + one.substring(1); }
        else if (seat && seat.answered) { item.className = 'answered'; item.title = T.hasAnswered; item.textContent = '\u2714 ' + one; }
        else if (seat && seat.word) { item.className = 'word'; item.title = T.hasWord; item.textContent = '\u25B6 ' + one; }
        else if (seat && seat.hand) { item.className = 'hand'; item.title = T.hasHand; item.textContent = '\u270B ' + one; }
        else { item.textContent = one; }
        list.appendChild(item);
      });
      var seat = mySeat(), before = mine;
      // moves on the trainer's board go to the trainer from one who has the word, and from everybody while the trainer asks
      mine = !!(seat && (seat.word || asking && !seat.trainer));
      if (mine && !before) { // it is this one's turn in the lesson: back to its board
        following = true;
        own = [];
      }
      $('hand').setAttribute('aria-pressed', seat && seat.hand ? 'true' : 'false');
      $('hand').hidden = mine;
      $('board-box').className = mine && atLesson() ? 'mine' : '';
      if (joined && !over) { $('head').textContent = text(asking ? 'asked' : mine ? 'word' : 'head', code); }
      $('answer').textContent = asking && answer ? text('answered', answer) : '';
      position();
    }

    /** Whether the board shows what the trainer shows. */
    function atLesson() {
      return following || !tree || !spot;
    }

    /** What the board shows: the trainer's board, or the position this one went to. */
    function sight() {
      if (!shown) { return null; }
      var seen = { fen: shown.fen, last: shown.last, marks: shown.marks, comment: shown.comment };
      if (!atLesson()) {
        var move = own.length ? own[own.length - 1] : null;
        seen = move ? { fen: move.fen, last: move.last, marks: [], comment: '' }
          : { fen: spot.fen, last: spot.last, marks: marksOf(spot.comment), comment: plain(spot.comment) };
      }
      seen.flipped = shown.flipped;
      seen.white = shown.white;
      seen.black = shown.black;
      return seen;
    }

    /** The game of the trainer's board as a tree, once the rules are there; what this one looked at stays if it is still in the game. */
    function grow() {
      if (!rules || !shown || typeof shown.pgn !== 'string') {
        tree = lead = null;
      } else if (!tree || tree.pgn !== shown.pgn) {
        // by its moves, not by which of the moves that follow it is: the game grows as the trainer shows more of it
        var kept = !following && spot ? movesTo(spot) : null;
        try { tree = treeOf(shown.pgn, rules.Chess); } catch (e) { tree = null; }
        spot = tree && kept ? nodeByMoves(tree, kept) : null;
      }
      lead = tree ? nodeAt(tree, shown.path) : null;
      // the trainer's move must be in the tree, at the position that came with it: the board goes by what came otherwise
      if (!lead || lead.fen.split(' ')[0] !== String(shown.fen).split(' ')[0]) { tree = lead = null; }
      if (!tree || !spot) {
        following = true;
        spot = null;
        own = [];
      }
    }

    /** The position on the board by the rules, for the moves on it; and the board, drawn. */
    function position() {
      game = null;
      picked = -1;
      targets = {};
      endDrag();
      $('promote').hidden = true;
      var seen = sight();
      if (rules && seen && seen.fen && joined && !over && (tree || mine)) {
        try { game = new rules.Chess(seen.fen); } catch (e) { game = null; }
      }
      if (seen) {
        draw(seen);
        showMoves(seen);
      }
    }

    /** Goes to a move of the game - or stays at the lesson, if that is the trainer's. */
    function goTo(node) {
      spot = node;
      own = [];
      following = false;
      settle();
    }

    function settle() {
      if (!own.length && spot === lead) { following = true; }
      if (following) { spot = null; }
      showPeople();
    }

    function backToLesson() {
      following = true;
      spot = null;
      own = [];
      showPeople();
    }

    /** A move of this one's own, off the lesson: a move of the game if there is that one, a move beside the game otherwise. */
    function wander(move) {
      if (!tree) { return; }
      if (following) {
        spot = lead;
        own = [];
        following = false;
      }
      var seen = sight(), next = null;
      if (!own.length) {
        spot.children.forEach(function (child) { if (child.san === move.san) { next = child; } });
      }
      if (next) {
        spot = next;
      } else {
        try {
          var after = new rules.Chess(seen.fen), played = after.move({ from: move.uci.substring(0, 2), to: move.uci.substring(2, 4),
            promotion: move.promotion || undefined });
          own.push({ san: played.san, fen: after.fen(), last: played.from + played.to, number: numberAfter(seen.fen) });
        } catch (e) { /* no move after all */ }
      }
      settle();
    }

    /** A step through the game with the arrow keys: back, or on along the first of the moves that follow. */
    function step(forward) {
      if (!tree || over) { return; }
      var from = following ? lead : spot;
      if (forward) {
        if (!own.length && from.children[0]) { goTo(from.children[0]); }
      } else if (!following && own.length) {
        own.pop();
        settle();
      } else if (from.parent) {
        goTo(from.parent);
      }
    }

    /** The moves of the piece on a square, by the square they lead to; a pawn that gets through has four to one square. */
    function pick(index) {
      var moves = game.moves({ square: nameOf(index), verbose: true });
      picked = moves.length ? index : -1;
      targets = {};
      moves.forEach(function (move) {
        var to = indexOf(move.to);
        (targets[to] = targets[to] || []).push({ uci: move.from + move.to + (move.promotion || ''), san: move.san, promotion: move.promotion || '' });
      });
      return moves.length > 0;
    }

    function unpick() {
      picked = -1;
      targets = {};
    }

    /**
     * A move on the board. On the trainer's board, from one whose turn it is in the lesson, it goes
     * to the trainer: as an answer while the trainer asks, as a move of the lesson with the word.
     * Any other is this one's own: a look around the game.
     */
    function play(move) {
      if (!mine || !atLesson()) {
        wander(move);
        return;
      }
      var path = (shown.path || []).join(',') || '-';
      if (socket && socket.readyState === 1) { socket.send((asking ? 'answer ' : 'move ') + path + ' ' + move.uci); }
      if (asking) {
        answer = move.san;
        $('answer').textContent = text('answered', answer);
      }
    }

    /** The piece that was picked goes to the square; a pawn that gets through asks first what it becomes. */
    function arrive(index) {
      var moves = targets[index], white = game.turn() === 'w';
      unpick();
      draw(sight());
      if (moves.length === 1) {
        play(moves[0]);
        return;
      }
      var chooser = $('promote');
      while (chooser.firstChild) { chooser.removeChild(chooser.firstChild); }
      ['q', 'r', 'b', 'n'].forEach(function (piece) {
        moves.forEach(function (move) {
          if (move.promotion !== piece) { return; }
          var button = document.createElement('button');
          button.type = 'button';
          button.title = move.san;
          button.setAttribute('aria-label', move.san);
          button.style.backgroundImage = 'url(' + (white ? 'w' : 'b') + piece + '.svg)';
          button.addEventListener('click', function (event) {
            event.stopPropagation();
            chooser.hidden = true;
            play(move);
          });
          chooser.appendChild(button);
        });
      });
      chooser.hidden = false;
    }

    // A piece is moved by dragging it, with a mouse or a finger, or by a click on it and a click
    // on where it goes. The board is drawn anew for every change, so the pointer is followed on
    // the board as a whole, not on its squares.
    var drag = null;

    function squareAt(x, y) {
      var under = document.elementFromPoint(x, y), cell = under && under.closest ? under.closest('#board > div') : null;
      return cell ? Number(cell.getAttribute('data-i')) : -1;
    }

    function endDrag() {
      if (drag && drag.ghost) { drag.ghost.remove(); }
      drag = null;
    }

    $('board').addEventListener('pointerdown', function (event) {
      if (!game || !shown || over || event.button > 0 || !$('promote').hidden) { return; }
      var index = squareAt(event.clientX, event.clientY);
      if (index < 0) { return; }
      event.preventDefault();
      if (picked >= 0 && targets[index]) { // the second click of two
        arrive(index);
        return;
      }
      if (index === picked || !pick(index)) {
        unpick();
        draw(sight());
        return;
      }
      draw(sight());
      drag = { from: index, x: event.clientX, y: event.clientY, ghost: null, pointer: event.pointerId };
      try { $('board').setPointerCapture(event.pointerId); } catch (e) { /* the pointer is followed without it too */ }
    });
    $('board').addEventListener('pointermove', function (event) {
      if (!drag || event.pointerId !== drag.pointer) { return; }
      if (!drag.ghost) {
        if (Math.hypot(event.clientX - drag.x, event.clientY - drag.y) < 5) { return; } // a click, so far
        var cell = $('board').querySelector('[data-i="' + drag.from + '"]'), piece = cell && cell.querySelector('i');
        if (!piece) { endDrag(); return; }
        var size = cell.getBoundingClientRect().width;
        drag.ghost = document.createElement('div');
        drag.ghost.className = 'ghost';
        drag.ghost.style.width = drag.ghost.style.height = size + 'px';
        drag.ghost.style.backgroundImage = piece.style.backgroundImage;
        drag.size = size;
        document.body.appendChild(drag.ghost);
        piece.style.opacity = '0.25';
      }
      drag.ghost.style.left = (event.clientX - drag.size / 2) + 'px';
      drag.ghost.style.top = (event.clientY - drag.size / 2) + 'px';
    });
    $('board').addEventListener('pointerup', function (event) {
      if (!drag || event.pointerId !== drag.pointer) { return; }
      var dragged = !!drag.ghost;
      endDrag();
      if (!dragged) { return; } // a click: the piece stays picked for the second one
      var index = squareAt(event.clientX, event.clientY);
      if (index >= 0 && targets[index]) {
        arrive(index);
      } else {
        unpick();
        draw(sight());
      }
    });
    $('board').addEventListener('pointercancel', function () {
      if (drag) {
        endDrag();
        unpick();
        if (shown) { draw(sight()); }
      }
    });
    $('promote').addEventListener('click', function () { $('promote').hidden = true; }); // beside the pieces: no move

    function draw(state) {
      var squares = squaresOf(state.fen), flipped = !!state.flipped, board = $('board');
      var last = state.last ? [indexOf(state.last.substring(0, 2)), indexOf(state.last.substring(2, 4))] : [];
      var coloured = {}, arrows = [];
      (state.marks || []).forEach(function (mark) {
        var colour = mark.charAt(0);
        if (!ARROW_COLOURS[colour]) { return; }
        if (mark.length >= 5) { arrows.push([colour, indexOf(mark.substring(1, 3)), indexOf(mark.substring(3, 5))]); }
        else { coloured[indexOf(mark.substring(1, 3))] = colour; }
      });
      while (board.firstChild) { board.removeChild(board.firstChild); }
      for (var at = 0; at < 64; at++) {
        var i = flipped ? 63 - at : at, cell = document.createElement('div'), piece = squares[i];
        cell.className = ((i >> 3) + (i & 7)) % 2 === 0 ? 'l' : 'd';
        if (last.indexOf(i) >= 0) { cell.className += ' last'; }
        if (coloured[i]) { cell.className += ' ' + coloured[i]; }
        if (i === picked) { cell.className += ' sel'; }
        if (targets[i]) { cell.className += ' target'; }
        cell.setAttribute('data-i', i);
        if (piece && 'kqrbnp'.indexOf(piece.toLowerCase()) >= 0) {
          var drawn = document.createElement('i');
          drawn.style.backgroundImage = 'url(' + (piece === piece.toUpperCase() ? 'w' : 'b') + piece.toLowerCase() + '.svg)';
          cell.appendChild(drawn);
        }
        // the names of the files along the bottom, of the ranks along the left
        if (at >= 56) { cell.appendChild(label('file', String.fromCharCode(97 + (i & 7)))); }
        if (at % 8 === 0) { cell.appendChild(label('rank', String(8 - (i >> 3)))); }
        board.appendChild(cell);
      }
      var svg = $('arrows');
      while (svg.firstChild) { svg.removeChild(svg.firstChild); }
      arrows.forEach(function (arrow) {
        if (arrow[1] < 0 || arrow[2] < 0) { return; }
        var from = flipped ? 63 - arrow[1] : arrow[1], to = flipped ? 63 - arrow[2] : arrow[2];
        var x1 = (from & 7) + 0.5, y1 = (from >> 3) + 0.5, x2 = (to & 7) + 0.5, y2 = (to >> 3) + 0.5;
        var length = Math.hypot(x2 - x1, y2 - y1) || 1, ux = (x2 - x1) / length, uy = (y2 - y1) / length;
        var bx = x2 - ux * 0.45, by = y2 - uy * 0.45;
        var line = document.createElementNS('http://www.w3.org/2000/svg', 'line');
        line.setAttribute('x1', x1); line.setAttribute('y1', y1); line.setAttribute('x2', bx); line.setAttribute('y2', by);
        line.setAttribute('stroke', ARROW_COLOURS[arrow[0]]); line.setAttribute('stroke-width', '0.16');
        line.setAttribute('stroke-linecap', 'round'); line.setAttribute('opacity', '0.8');
        var head = document.createElementNS('http://www.w3.org/2000/svg', 'polygon');
        head.setAttribute('points', [x2 - ux * 0.1, y2 - uy * 0.1, bx - uy * 0.22, by + ux * 0.22, bx + uy * 0.22, by - ux * 0.22].join(' '));
        head.setAttribute('fill', ARROW_COLOURS[arrow[0]]); head.setAttribute('opacity', '0.8');
        svg.appendChild(line); svg.appendChild(head);
      });
      $('top-name').textContent = (flipped ? state.white : state.black) || '';
      $('bottom-name').textContent = (flipped ? state.black : state.white) || '';
      $('top-dot').className = 'dot ' + (flipped ? 'white' : 'black');
      $('bottom-dot').className = 'dot ' + (flipped ? 'black' : 'white');
      $('comment').textContent = state.comment || '';
    }

    function piece(kind, className, textContent) {
      var made = document.createElement(kind);
      if (className) { made.className = className; }
      if (textContent) { made.textContent = textContent; }
      return made;
    }

    /**
     * The moves beside the board. With the game as a tree: all of it, the variations in brackets,
     * the trainer's move marked, and the move this one looks at; a move is gone to with a click.
     * Without: the moves that led to the trainer's board, as they came.
     */
    function showMoves() {
      showHead();
      var moves = $('moves');
      while (moves.firstChild) { moves.removeChild(moves.firstChild); }
      if (!tree) {
        var line = String(shown.moves || ''), cut = line.lastIndexOf(' ');
        moves.appendChild(document.createTextNode(line.substring(0, cut + 1)));
        if (line) { moves.appendChild(piece('b', 'now', line.substring(cut + 1))); }
        moves.scrollTop = moves.scrollHeight;
      } else {
        if (plain(tree.root.comment)) { moves.appendChild(piece('span', 'cm', plain(tree.root.comment) + ' ')); }
        if (tree.root.children[0]) { writeLine(tree.root.children[0], moves, true); }
        var marked = moves.querySelector(atLesson() ? '.now' : '.here');
        if (marked && marked.scrollIntoView) { marked.scrollIntoView({ block: 'nearest' }); }
      }
      // the moves of this one's own, after the move of the game they began at
      var mineLine = $('own');
      while (mineLine.firstChild) { mineLine.removeChild(mineLine.firstChild); }
      mineLine.hidden = atLesson() || !own.length;
      if (!mineLine.hidden) {
        mineLine.appendChild(document.createTextNode(T.own + ' '));
        own.forEach(function (move, i) {
          var numbered = i === 0 || move.number.indexOf('...') < 0;
          mineLine.appendChild(piece(i === own.length - 1 ? 'b' : 'span', i === own.length - 1 ? 'here' : '', (numbered ? move.number + ' ' : '') + move.san));
          mineLine.appendChild(document.createTextNode(' '));
        });
      }
      $('away').hidden = atLesson();
    }

    /** What is said of the game above its moves, and the button that saves it; read anew only when the game is another. */
    var headPgn = null, headTags = {};

    function showHead() {
      var pgn = typeof shown.pgn === 'string' ? shown.pgn : '';
      if (pgn !== headPgn) {
        headPgn = pgn;
        headTags = pgn ? pgnParts(pgn).tags : {};
        var head = headOf(headTags);
        $('game-title').textContent = head.title;
        $('game-info').textContent = head.info;
        $('game-head').hidden = !pgn;
      }
    }

    /** Saves the game of the lesson as the trainer has it now: a file made here, of what the page has. */
    $('download').addEventListener('click', function () {
      if (!headPgn) { return; }
      var link = document.createElement('a'), address = URL.createObjectURL(new Blob([headPgn], { type: 'application/x-chess-pgn' }));
      link.href = address;
      link.download = fileOf(headTags, 'lesson-' + code);
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(function () { URL.revokeObjectURL(address); }, 10000);
    });

    /** A line of the game from its first move on; after each move, the others that could be played instead, in brackets. */
    function writeLine(first, into, main) {
      var numbered = true;
      for (var node = first; node; node = node.children[0]) {
        if (node.before) { into.appendChild(piece('span', 'cm', node.before + ' ')); numbered = true; }
        var number = numberAfter(node.parent.fen), white = number.indexOf('...') < 0;
        var signs = node.suffix + node.nags.map(function (n) { return NAGS[n] || ''; }).join('');
        var move = piece('span', 'mv' + (node === lead ? ' now' : '') + (!atLesson() && node === spot ? (own.length ? ' from' : ' here') : ''),
          (white || numbered ? number + '\u00a0' : '') + node.san + signs);
        move.setAttribute('data-id', node.id);
        move.title = T.moveTip;
        into.appendChild(move);
        into.appendChild(document.createTextNode(' '));
        numbered = false;
        if (plain(node.comment)) { into.appendChild(piece('span', 'cm', plain(node.comment) + ' ')); numbered = true; }
        var others = node === node.parent.children[0] ? node.parent.children.slice(1) : [];
        others.forEach(function (other) {
          var variation = piece('span', 'var');
          variation.appendChild(document.createTextNode('('));
          writeLine(other, variation, false);
          if (variation.lastChild && variation.lastChild.nodeType === 3) { variation.removeChild(variation.lastChild); }
          variation.appendChild(document.createTextNode(') '));
          into.appendChild(variation);
          numbered = true;
        });
      }
    }

    $('moves').addEventListener('click', function (event) {
      var move = event.target.closest ? event.target.closest('.mv') : null;
      if (move && tree && !over) { goTo(tree.nodes[Number(move.getAttribute('data-id'))]); }
    });
    $('back').addEventListener('click', backToLesson);
    document.addEventListener('keydown', function (event) {
      var where = event.target && event.target.tagName;
      if (where === 'INPUT' || where === 'TEXTAREA' || event.ctrlKey || event.metaKey || event.altKey || $('lesson').hidden) { return; }
      if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
        event.preventDefault();
        step(event.key === 'ArrowRight');
      } else if (event.key === 'Escape' && !atLesson()) {
        backToLesson();
      }
    });

    function label(kind, what) {
      var sign = document.createElement('span');
      sign.className = kind;
      sign.textContent = what;
      return sign;
    }

    function finish(message) {
      over = true;
      if (window.LessonVideo) { window.LessonVideo.leave($('video-box')); }
      $('video-card').hidden = true;
      $('head').textContent = message;
      $('say').disabled = true;
      $('say-go').disabled = true;
      if (!joined) {
        $('enter-note').textContent = message;
      }
      if (socket) { try { socket.close(); } catch (e) { /* closed already */ } }
    }

    function got(message) {
      var p = parts(message), word = p[0], rest = p[1];
      if (word === 'joined') {
        var words = rest.split(' ');
        joined = true;
        attempt = 0;
        $('enter').hidden = true;
        $('lesson').hidden = false;
        $('head').textContent = text('head', words[0]);
        $('video').href = 'https://meet.jit.si/' + encodeURIComponent(words[1] || '');
        $('video').hidden = false;
        if (!$('board').firstChild) {
          draw({ fen: '8/8/8/8/8/8/8/8' });
          // the rules of chess, for the game with its variations and for moves on the board
          import('./chess.js').then(function (library) {
            rules = library;
            if (shown) { grow(); position(); }
          }, function () { /* without them the page shows the trainer's board only */ });
          var wait = document.createElement('span');
          wait.className = 'wait';
          wait.textContent = T.notyet;
          $('moves').appendChild(wait);
        }
      } else if (word === 'state') {
        var state = null;
        try { state = JSON.parse(rest); } catch (e) { /* a board in a form this page does not know */ }
        if (state) {
          shown = state;
          grow();
          position();
        }
      } else if (word === 'chat') {
        var tab = rest.indexOf('\t');
        if (tab >= 0) {
          var line = document.createElement('p'), from = document.createElement('b');
          from.textContent = rest.substring(0, tab) + ': ';
          line.appendChild(from);
          line.appendChild(document.createTextNode(rest.substring(tab + 1)));
          $('talk').appendChild(line);
          $('talk').scrollTop = $('talk').scrollHeight;
        }
      } else if (word === 'pass') {
        pass = rest;
      } else if (word === 'people') {
        names = rest.split('\t').filter(function (one) { return one; });
        who = { me: who.me, seats: [] }; // who is who comes right after
        showPeople();
      } else if (word === 'video') {
        // the lesson has video of its own: it is beside the board, and the link to a room elsewhere goes
        var between = rest.indexOf(' ');
        if (between > 0 && window.LessonVideo) {
          window.LessonVideo.offer($('video-box'), rest.substring(0, between), rest.substring(between + 1), lang,
            function () { if (socket && socket.readyState === 1) { socket.send('video'); } });
          $('video-card').hidden = false;
          $('video').hidden = true;
        }
      } else if (word === 'asking') {
        asking = rest === 'on';
        answer = '';
        showPeople();
      } else if (word === 'seats') {
        who = seatsOf(rest);
        showPeople();
      } else if (word === 'ended') {
        finish(T.over);
      } else if (word === 'error' && T[rest]) {
        finish(T[rest]);
      }
    }

    function connect() {
      $('enter-note').textContent = T.connecting;
      socket = new WebSocket(socketAddress(location));
      socket.onopen = function () { socket.send(pass ? 'rejoin ' + code + ' ' + pass + ' ' + name : 'join ' + code + ' ' + name); };
      socket.onmessage = function (event) { if (typeof event.data === 'string') { got(event.data); } };
      socket.onclose = function () {
        if (over) { return; }
        if (!joined || attempt >= AGAIN.length) { finish(T.lost); return; }
        $('head').textContent = T.waiting;
        setTimeout(connect, AGAIN[attempt++] * 1000);
      };
    }

    $('enter-form').addEventListener('submit', function (event) {
      event.preventDefault();
      code = $('code').value.replace(/[^A-Za-z0-9]/g, '').toUpperCase();
      name = $('name').value.replace(/\s+/g, ' ').trim();
      if (!code) { return; }
      try { localStorage.setItem('openchessdb.lesson.name', name); } catch (e) { /* no storage */ }
      over = false;
      connect();
    });
    $('hand').addEventListener('click', function () {
      var up = $('hand').getAttribute('aria-pressed') !== 'true';
      if (socket && socket.readyState === 1) { socket.send('hand ' + (up ? 'on' : 'off')); }
    });
    $('say-form').addEventListener('submit', function (event) {
      event.preventDefault();
      var said = $('say').value.replace(/\s+/g, ' ').trim();
      if (said && socket && socket.readyState === 1) { socket.send('chat ' + said); }
      $('say').value = '';
    });
  })();
}
