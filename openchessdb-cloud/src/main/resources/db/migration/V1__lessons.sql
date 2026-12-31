-- The lessons, so that those going on are still there after the service was started again.
-- A lesson that is over stays, as what there is to know of it afterwards: when, how long, how busy.
-- Nothing of the people is kept - no names, nothing that was said -, and of what lets somebody
-- back in (the key of the trainer, the passes of the others) only a SHA-256, gone with the lesson.

create table lesson (
    id          bigint generated always as identity primary key,
    code        varchar(16)  not null,
    key_hash    varchar(64)  not null,
    room        varchar(64)  not null,
    locked      boolean      not null default false,
    -- how many numbers were given to people: the next one to come gets the one after
    seats       integer      not null default 0,
    begun_at    timestamptz  not null,
    touched_at  timestamptz  not null,
    ended_at    timestamptz,
    most        integer      not null default 0,
    boards      integer      not null default 0,
    said        integer      not null default 0
);

-- a code is one lesson's while that lesson goes on; afterwards another may get it
create unique index lesson_code_going_on on lesson (code) where ended_at is null;
create index lesson_ended_at on lesson (ended_at);

create table lesson_pass (
    lesson_id   bigint       not null references lesson (id) on delete cascade,
    pass_hash   varchar(64)  not null,
    primary key (lesson_id, pass_hash)
);
