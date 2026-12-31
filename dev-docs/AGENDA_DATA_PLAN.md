# Agenda-data: using the rest of the feed

Status: **Planned**  
Branch: `ys-55`  
Feed: `https://datatracker.ietf.org/api/meeting/{n}/agenda-data`  
Constraint: keep the existing sessions, blocks, and rooms schema, and keep session ids as the Datatracker session id.

The import already reads session id, title, start, duration, room, `type`, `purpose`, BoF flag, status, agenda URL, group acronym, and area. Coffee carts stay on the schedule: agenda-data marks them as `other`, so the old title filter is no longer needed. This plan covers the fields that are still unused. Slot names come first.

## 1. Slot names

`slotName` is the official label for the timeslot. On IETF 127 every regular session is `Session I`, `Session II`, `Session III`, or `Session IV`. Breaks and other events use the event name, for example `Lunch`, `Beverage Break`, and `Coffee`.

The schedule grid currently ignores `slotName`. For a regular block it counts parallel sessions, sorts the start times of each day, and invents `Mon Session I`, `Mon Session II`, and so on. That guess can drift from the published agenda. IETF 127 has four WG slots on meeting days, so the grid has to show Session IV when the feed says Session IV.

Plan:

- Store `slotName` on the in-memory `Meeting` while decoding agenda-data.
- For a regular block, set the block title from `slotName`, with the same short day prefix the grid uses today (`Mon Session IV`).
- Group a block by start and end time, as today. Do not group by `slotId`: on IETF 127 each room has its own `slotId`, even when the rooms share one `slotName` and one start time.
- Keep the current numbering heuristic only for the legacy `agenda.json` path, which has no `slotName`.
- Leave non-regular block titles as the event name. Their `slotName` is that same name.

Check on the Pixel against IETF 127: each WG day shows Session I through Session IV, and those labels match the Datatracker agenda.

## 2. Fields that fit existing columns

These can be stored without a schema change. Agenda sessions currently leave most of these columns empty.

| Feed field | Column | Why |
| --- | --- | --- |
| `note` | `sessions.session_abstract` | 25 IETF 127 items have a note. The session detail Content tab already reads this column. Agenda sessions currently write null. |
| `location.name` | `rooms.room_floor` | Ballroom Level or Lobby Level. Rooms currently store a blank floor. Lunches have no room. |
| `links.recordings[].url` | `sessions.session_youtube_url` | 150 of 172 regular sessions have a YouTube recording. The detail screen already has a YouTube link slot. |
| `slug` | `sessions.session_slug` | Stable per-session slug, for example `127-2026-11-16-mon-1700-art-dispatch`. |
| `links.onsiteTool` | Join tab URL | The official onsite link is `...?session=35907`. The Join tab currently builds `...?group=httpbis` from the acronym parsed out of the title. |

`links.videoStream`, `links.audioStream`, and `links.sessionRecording` are the matching remote and recording URLs. Use `onsiteTool` for the in-person Join tab, and keep the others for a later links pass.

## 3. Useful, but needs a UI decision

- `links.chat` and `links.chatArchive` are present on every item. There is no column for them today.
- `floors` has venue maps, room names, functional names, and coordinates. A floor plan is a new screen.
- `meeting.infoNote` and `meeting.timezone` arrive in the same response. Meeting metadata currently comes from a different API.
- `categories` is the official area and group filter tree, including BoF markers.

## 4. Slides and drafts

Slide URLs and Internet-Draft materials are not in agenda-data. They were in `agenda.json`. Keep `session_res_uri` as `/api/v1/meeting/session/{id}/`.

When the Content tab opens, load that session detail:

- Store slide documents as `title|||url`, using the document title and the Datatracker presentation order.
- Store draft documents whose names start with `draft-`.
- Show only what Datatracker attached to that session. A session page can have an empty Internet-Drafts section even when the agenda text names drafts.

Items with `status` of `canceled`, `resched`, or `deleted` stay omitted. On IETF 127 those are the rows with no agenda URL. The scheduled replacement slot is a separate item and does have an agenda URL.

## 5. Order of work

1. Slot names on the schedule grid.
2. Session note, floor, YouTube recording, and slug, using the columns that already exist.
3. Join tab URL from `links.onsiteTool`.
4. Chat links, floor plans, and meeting notes, only after the grid and session detail use the fields above.

Test each step on the Pixel. With IETF 128 still unpublished, a sync falls back to IETF 127.
