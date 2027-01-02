# Agenda-data: using the rest of the feed

Status: **Done for this pass**  
Branch: `ys-55`  
Feed: `https://datatracker.ietf.org/api/meeting/{n}/agenda-data`  
Constraint: keep the existing sessions, blocks, and rooms schema, and keep session ids as the Datatracker session id.

The import already reads session id, title, start, duration, room, `type`, `purpose`, BoF flag, status, agenda URL, group acronym, and area. Coffee carts stay on the schedule: agenda-data marks them as `other`, so the old title filter is no longer needed. This document records the remaining agenda-data fields, what landed, and what is still later work.

Checked on the Pixel against IETF 127. With IETF 128 still unpublished, a sync falls back to IETF 127.

## 1. Slot names

`slotName` is the official label for the timeslot. On IETF 127 every regular session is `Session I`, `Session II`, `Session III`, or `Session IV`. Breaks and other events use the event name, for example `Lunch`, `Beverage Break`, and `Coffee`.

Done:

- Store `slotName` on the in-memory `Meeting` while decoding agenda-data.
- For a regular block, set the block title from `slotName`, with the short day prefix (`Mon Session IV`).
- Group a block by start and end time. Do not group by `slotId`: on IETF 127 each room has its own `slotId`, even when the rooms share one `slotName` and one start time.
- Keep the numbering heuristic only for the legacy `agenda.json` path, which has no `slotName`. That fallback already has Roman numerals through X.
- Leave non-regular block titles as the event name. Their `slotName` is that same name.

On the Pixel, IETF 127 WG days show Session I through Session IV.

## 2. Fields that fit existing columns

These are stored without a schema change.

| Feed field | Column | What the app does |
| --- | --- | --- |
| `note` | `sessions.session_abstract` | 25 IETF 127 items have a note. Content shows it in italics on a distinct background. |
| `location.name` | `rooms.room_floor` | Ballroom Level or Lobby Level. Side-meeting room inserts keep the agenda floor. |
| `links.recordings[]` | `sessions.session_youtube_url` | All recording entries, stored as `title\|\|\|url` joined by `::`. Content shows them under **Meeting recordings**. A YouTube URL is labeled **YouTube video**. An older meeting can also publish an MP3 titled `Audio recording for …`. |
| `links.sessionRecording` | same column | Meetecho session recording, labeled **Meetecho recording**. Useful on a tablet; the player is heavy on a phone. |
| `slug` | `sessions.session_slug` | Stable per-session slug, for example `127-2026-11-16-mon-1700-art-dispatch`. |
| `links.onsiteTool` | `sessions.session_moderator_url` | Official Join URL, for example `...?session=35907`. Join falls back to `...?group=` when the stored URL is missing. |

`links.videoStream` and `links.audioStream` stay unused. Both are live session links. The MP3 stream is not kept as a recording after the session. After the meeting, the audio is in the YouTube video and the Meetecho recording. [#57](https://github.com/ietfsched/ietfsched/issues/57) is closed.

Recordings accumulate during the meeting and are present for past sessions. Upcoming sessions often have none yet; a later sync fills them in.

## 3. Meeting metadata and categories

Done:

- Prefer `meeting.timezone` when the schedule is loaded. For IETF 127 that value is `America/Los_Angeles`. Meeting detection still reads the meeting-list API before the schedule loads.
- Use `categories` for area, group, and BoF classification. On IETF 127 the BoF keywords match session `isBoF`: `audit`, `evp`, `mole`, `mtahooks`, `squad`.

## 4. Later

- `floors` has venue maps, room names, functional names, and coordinates. A floor plan is a future screen. Room floors from `location.name` are already stored.
- `links.chat` and `links.chatArchive` stay unused. People use Meetecho chat.
- `meeting.infoNote` and `meeting.warningNote`, until there is a concrete place to show them. The home strip is a single status line, and the app has no screen for meeting HTML notes.
- `links.videoStream` and `links.audioStream`, if a live remote or audio-only Join path is wanted later.

## 5. Slides and drafts

Slide URLs and Internet-Draft materials are not in agenda-data. They were in `agenda.json`. Keep `session_res_uri` as `/api/v1/meeting/session/{id}/`.

When the Content tab opens, load that session detail:

- Store slide documents as `title\|\|\|url`, using the document title and the Datatracker presentation order.
- Store draft documents whose names start with `draft-`.
- Show only what Datatracker attached to that session. A session page can have an empty Internet-Drafts section even when the agenda text names drafts.

Items with `status` of `canceled`, `resched`, or `deleted` stay omitted. On IETF 127 those are the rows with no agenda URL. The scheduled replacement slot is a separate item and does have an agenda URL.

## 6. Order of work

1. Slot names on the schedule grid, including a variable number of slots up to 10. **Done.**
2. Session note, shown in italics on a distinct background; floor; recordings for past sessions; and slug, using the columns that already exist. **Done.**
3. Join tab URL from `links.onsiteTool`. **Done.**
4. Meeting timezone from `meeting.timezone`. **Done.**
5. Area, group, and BoF classification from `categories`. **Done.**
6. Meetecho session recording under Meeting recordings. **Done.** [#57](https://github.com/ietfsched/ietfsched/issues/57) closed.
7. Floor plans, meeting notes, chat links, and the live `videoStream` / `audioStream` links later.
