# openchessdb-cloud

The service behind what OpenChessDB does over the internet. For now that is one thing: lessons on
a shared board. It is a Spring Boot application (Spring MVC and WebSocket on Tomcat, virtual
threads); it needs Java 25.

## What it does

- A trainer begins a lesson in OpenChessDB and gets a code. Others join by the code, in
  OpenChessDB or in a browser (the service hands out the page for that, from `static/`).
- One who follows raises a hand; the trainer gives the word, and the moves of the one who has it
  go to the trainer's program, which plays them on the board of the lesson. In the browser the
  rules of chess for that come from chess.js, which the service hands out with the page.
- In the browser the page shows the whole game with its variations and comments, read from the
  PGN that comes with the trainer's board. One who follows can go through it - by a click on a
  move, or the arrow keys - and try moves of their own on the board; nothing of that leaves the
  page. *Back to the lesson* (or Esc) shows the trainer's board again, and so does getting the
  word or a question of the trainer.
- The trainer can ask everybody for a move: each answers alone, and the service tells only the
  trainer what was answered. The trainer can lock the lesson and send somebody away.
- The service passes the trainer's board and the talk on to everybody in the lesson and keeps the
  last board for those who come later.
- Nothing is written to disk and there are no accounts. A lesson is gone when its trainer ends it,
  five minutes after the trainer's connection broke for good, or after twelve hours without a word.

## How it is built

A Spring Boot application in layers, each in a package of `cz.openchessdb.cloud`:

| Package | What is in it |
|---|---|
| `web` | the connections (`LessonSocketHandler`, what a controller is to a page), the lines of the protocol (`LessonProtocol`), the headers of the pages |
| `service` | `LessonService`: a method for each thing that can be done in a lesson. It sends nothing: what follows for the people and for the video server it says as events (`LessonEvent`) |
| `domain` | `Lesson` and `Member`: who is in a lesson, who leads it, who has the word |
| `repository` | `LessonRepository`, where the lessons are kept; today in memory (`InMemoryLessonRepository`) |
| `connector` | `LiveKitClient`: the tokens of the video rooms, and what the LiveKit server is told |
| `config` | the settings |

Nothing is written to disk yet. A database comes in as another `LessonRepository`; the methods
of `LessonService` are then its transactions, and those who listen to its events - the
connections, the video server - do so after a transaction is through
(`@TransactionalEventListener`), so that nothing goes out for what was not kept. What belongs
to a live connection - the queue of what waits to be sent - stays in memory.

## Running it

```
mvn -f openchessdb-cloud/pom.xml package
java -jar openchessdb-cloud/target/openchessdb-cloud-<version>-exec.jar
```

It listens on 127.0.0.1:8787, plain HTTP: it is meant to stand behind a web server that does the
encryption. With nginx:

```
location ^~ /lesson/ {   # ^~: before the rules of the site for css, png, svg...
    proxy_pass http://127.0.0.1:8787/;
    proxy_http_version 1.1;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_read_timeout 120s;
}
```

## Putting it on a server

`dist/deploy-cloud.sh` does it from your machine: it builds the jar, copies it to the server,
installs it under `/opt/openchessdb-cloud` as a systemd service that runs as a user of its own,
starts it and waits until it is healthy; if it is not, the version before is put back.

```
DEPLOY_HOST=user@server dist/deploy-cloud.sh
```

Then it sees to nginx, so that the lessons are at `/lesson/` of `openchessdb.cz` and of
`openchessdb.com` (`DOMAINS` names others): it writes the lines above to
`/etc/nginx/snippets/openchessdb-lesson.conf` and adds an `include` of it to the server blocks
those addresses have already - the ones with TLS. It makes no server block and no certificate;
an address nginx does not serve yet is named and left alone. What it changes is copied to
`/var/backups/openchessdb-nginx` first and put back if nginx does not take the result.

The server needs Java 25, systemd, curl, nginx and a user who may use sudo. The head of the
script lists what can be set.

OpenChessDB looks for the service at `https://openchessdb.cz/lesson/`; another address - such as
`http://localhost:8787/` - is entered in the dialog that begins or joins a lesson.

## Video

A lesson has a link to a room of Jitsi Meet. With a [LiveKit](https://livekit.io) server of your
own it has video of its own instead: `LIVEKIT=1 DEPLOY_HOST=user@server dist/deploy-cloud.sh`
installs one on the server, makes its key and ties it to this service. The service then gives
everybody in a lesson a way into the room of the lesson (a token signed with that key, good for ten minutes to join with and
asked for anew whenever somebody joins the video; the key itself never leaves the server). In a browser the video is beside the board; the trainer, who
leads the lesson in OpenChessDB, opens the page of the video alone with the button *Video*.
Somebody the trainer sends away leaves the video room too, and the room is closed with the lesson.

The video itself goes over TCP 7881 and UDP 7882 straight to the LiveKit server: both must be
open in the firewall of the hosting. People behind a firewall that lets nothing of that through
do not get in; a TURN server, which LiveKit has built in, would help them, and is not set up here.

## Settings

Everything is in `application.yaml` and can be given another value the ways Spring Boot knows: on
the command line (`--server.port=9000`), in the environment (`SERVER_PORT=9000`,
`OPENCHESSDB_LESSONS_MAX_PEOPLE=100`) or in an `application.yaml` beside the jar.

| Setting | Default | |
|---|---|---|
| `server.port`, `server.address` | 8787, 127.0.0.1 | where the lessons and their page are |
| `management.server.port`, `.address` | 8788, 127.0.0.1 | where health and numbers are |
| `openchessdb.lessons.max-people` | 50 | people in a lesson, the trainer among them |
| `openchessdb.lessons.max-lessons` | 500 | lessons at a time |
| `openchessdb.lessons.max-connections` | 3000 | connections at a time |
| `openchessdb.lessons.max-lessons-per-address` | 10 | lessons at a time begun from one address of the internet |
| `openchessdb.lessons.max-connections-per-address` | 100 | connections at a time from one address (a classroom behind one counts as one) |

The address is the one the web server in front names in `X-Forwarded-For`; only a web server on
the same machine is believed - a web server elsewhere (another container, say) is named in
`OPENCHESSDB_PROXIES`, as a regular expression or a list of networks such as `172.18.0.0/16`;
without that everybody behind it counts as one address. Connections straight from the machine
itself are not counted. An
address is neither logged nor written down - so the lessons that were going on before the service
was started anew count for no address.
| `openchessdb.lessons.without-trainer` | 5m | how long a lesson waits for a trainer whose connection broke |
| `openchessdb.lessons.idle` | 12h | a lesson in which nothing happens is over after so long |
| `openchessdb.lessons.burst`, `.burst-window` | 60, 3s | more messages than that from one client end its connection |
| `openchessdb.lessons.max-message-size` | 256KB | the longest message |
| `openchessdb.lessons.send-queue` | 256 | messages that may wait for a client that reads slowly |
| `openchessdb.lessons.ping`, `.silence` | 25s, 75s | how often a connection is asked whether it is alive, and when it is given up |
| `openchessdb.video.url` | (none) | where people reach the LiveKit server: `wss://...`, or a path beside the page (`livekit`) |
| `openchessdb.video.api-key`, `.api-secret` | (none) | its key; set in the environment of the service, never in a repository |
| `openchessdb.video.api` | http://127.0.0.1:7880 | where this service reaches it |
| `openchessdb.video.students-publish` | true | false: those who follow only watch and listen |
| `openchessdb.lessons.tidy-every`, `.report-every` | 30s, 15m | how often lessons that are over are cleared, and the log says how busy the service is |

## The database

Unless told otherwise the service keeps the lessons in memory, and a lesson is gone when the
service stops. With the profile `database` the lessons are written to PostgreSQL as well, and those
going on are there again after the service was started anew - after a deploy, for one: the
application and the page come back by themselves, the trainer with the key of the lesson, the
others with their passes, also into a locked lesson. The trainer's board comes with the trainer; a
hand that was up, the word and a question that was asked are not kept.

```
SPRING_PROFILES_ACTIVE=database
OPENCHESSDB_DB_URL=jdbc:postgresql://127.0.0.1:5432/openchessdb
OPENCHESSDB_DB_USER=openchessdb
OPENCHESSDB_DB_PASSWORD=...        # in the environment of the service, never in a repository
```

`DATABASE=1 dist/deploy-cloud.sh` sets all of this up on the server. The schema (`cloud`) is made
and kept up to date by Flyway when the service starts, from `src/main/resources/db/migration`; the
code reads and writes with jOOQ, whose classes are generated from that schema at every build.

What is in the database: the code of a lesson, its video room, whether it is locked, when it began
and when something happened in it last, how busy it was - and, as a SHA-256 only and only while
the lesson goes on, what its trainer and the others come back with. No names, nothing that was
said, no boards. A lesson that is over stays as a row of numbers. No lesson waits for the
database: what is to be written is handed to one thread that writes behind, so a database that is
slow or does not answer does not stop a lesson - the log says what could not be written. A service
that is stopped as it should be writes what waits first; one that is killed may lose the last
changes.

Building this module needs Docker: the jOOQ classes are generated from a throwaway PostgreSQL
started in a container, and the tests of the database run against one too. The rest of the project
is built without it by `mvn -DskipCloud ...`.

## Watching it

The log says, at INFO, when a lesson begins, when somebody joins or leaves, when the trainer's
connection is gone and back, and when a lesson is over - with how long it took, how many people it
had, how many boards were shown and how much was said. A lesson is named by its code; names of
people and what they say are never logged. Refusals (a full lesson, a wrong code, a client that
floods) are logged too, the serious ones at WARN. `--logging.level.cz.openchessdb.cloud=DEBUG`
adds every connection.

The log goes to the console and to a file, `logs/openchessdb-cloud.log` beside where the service
was started: a new file every day and whenever it reaches 10 MB, the older ones packed
(`openchessdb-cloud.log.2026-12-29.0.gz`), kept for 30 days and 300 MB at most.
`OPENCHESSDB_LOG_FILE` (or `--logging.file.name=`) names another file; set empty, nothing is
written to a file. Installed by `dist/deploy-cloud.sh`, the service writes to
`/var/log/openchessdb-cloud/openchessdb-cloud.log` and, as before, to the journal
(`journalctl -u openchessdb-cloud`).

On the management port (not the one the web server passes on):

- `/actuator/health` - with `/actuator/health/liveness` and `/readiness`
- `/actuator/info` - the build, and the lessons, people and connections of the moment
- `/actuator/metrics/openchessdb.lessons`, `openchessdb.lessons.people` - gauges;
  `openchessdb.lessons.begun`, `openchessdb.lessons.ended` (by `reason`: trainer, away, idle),
  `openchessdb.lessons.refused` (by `reason`) - counters

When the service stops, those connected are told so; lessons are kept in memory only, so they end
with it.

## A lesson, step by step

```mermaid
sequenceDiagram
    autonumber
    participant T as Trainer (OpenChessDB)
    participant S as Lesson service
    participant F as Follower (browser or OpenChessDB)
    participant L as LiveKit

    Note over T,F: The lesson begins
    T->>S: create NAME
    S-->>T: created CODE KEY ROOM
    S-->>T: video URL TOKEN
    T->>S: state (game, move, flipped)
    Note over T,F: The trainer hands out the link with the code
    F->>S: join CODE NAME
    S-->>F: joined CODE ROOM, pass PASS
    S-->>F: state, video URL TOKEN
    S-->>T: people, seats
    S-->>F: people, seats

    Note over T,F: The shared board
    T->>S: state (every move, arrow, another game)
    S-->>F: state

    Note over T,F: The talk
    F->>S: chat TEXT
    S-->>T: chat NAME TEXT
    S-->>F: chat NAME TEXT

    Note over T,F: A hand, the word, a follower's move
    F->>S: hand on
    S-->>T: seats (hand)
    T->>S: word ID
    S-->>F: seats (word)
    F->>S: move PATH UCI
    S-->>T: move ID PATH UCI
    T->>S: state (the move played)
    S-->>F: state

    Note over T,F: A question for everybody
    T->>S: ask on
    S-->>F: asking on
    F->>S: answer PATH UCI
    S-->>T: answer ID PATH UCI
    S-->>F: seats (answered)
    T->>S: ask off
    S-->>F: asking off

    Note over T,L: Video (where the service has a LiveKit server)
    F->>S: video
    S-->>F: video URL TOKEN (good for ten minutes)
    F->>L: connect with the token
    L-->>F: picture and sound
    T->>S: video
    S-->>T: video URL TOKEN
    T->>L: video.html in the browser connects with the token

    Note over T,L: Locking, sending somebody away
    T->>S: lock on
    Note right of S: a later join gets "error locked"
    T->>S: kick ID
    S-->>F: error kicked, connection closed
    S->>L: RemoveParticipant

    Note over T,L: The end
    T->>S: end
    S-->>F: ended
    S->>L: DeleteRoom
```

Everything but the video goes over one WebSocket connection at `/ws`; the service passes it on
and keeps the rules (who the trainer is, who has the word, the limits). The video's signalling
goes through the web server to LiveKit, picture and sound straight to LiveKit; the service only
signs the tokens and tells LiveKit whom to remove and when to close the room. A follower who
lost the connection joins again with `join`, the trainer with `resume CODE KEY NAME`; without
its trainer a lesson lasts five minutes.

## The messages

Lines of text over a WebSocket at `/ws`; see `LessonProtocol.java`. The state of the board is JSON that
the service does not look into; `Lesson.write` in `openchessdb-ui` says what it holds.
