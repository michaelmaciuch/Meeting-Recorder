# Changelog

All notable changes to Meeting Recorder, newest version first. Please report
bugs and wishes as a [GitHub issue](https://github.com/michaelmaciuch/Meeting-Recorder/issues).

*Deutsche Fassung: [CHANGELOG.md](CHANGELOG.md)*

## 1.7.7 – 2026-12-10

### Fixed
- **Test email without an address on the account:** The initial admin account has no email address, so “Test connection” in the mail settings always failed with “Your account has no email address”. A recipient field next to the test button now lets you choose the address; it is prefilled with your own.
- **Add an email address later:** Under *Admin > Users* you can set or clear the email address of any account. For AD and SSO accounts, the next sign-in overwrites it if the provider supplies an address.

## 1.7.6 – 2026-12-10

### Fixed
- **Greeting still named `!rec delete`:** If the older default notice (“Automatische Audioaufzeichnung wurde gestartet …”) was still stored, the delete command stayed. The notice now always names `!rec help`: a stored text containing `${STOP}` or `${DELETE}` is replaced by the default notice. The link to end the recording stays.

## 1.7.5 – 2026-12-10

### Fixed
- **1.7.4 failed to start:** The database migration for the new recording notice aborted at startup (“No value provided for placeholder: ${PAUSE}”). It runs through now; please skip 1.7.4.

## 1.7.4 – 2026-12-10

### Improved
- **Clearer bot greeting in the chat:** The recording notice now points to `!rec help` for the list of all commands instead of `!rec delete`. The link to end the recording without a chat message stays. A notice you customised yourself is kept.

## 1.7.3 – 2026-12-10

### Fixed
- **White screen when opening a recording:** The recording detail view crashed while loading (React error #310) and showed only a blank page. It opens normally again.

## 1.7.2 – 2026-12-10

### Improved
- **Icons in the header:** “Info” and “Sign out” are now shown as icons instead of text. A tooltip on hover tells what is behind them.
- **Icons on recording buttons:** “Record screen” and “Upload recording” now carry a matching icon next to their label.

## 1.7.1 – 2026-12-10

### Added
- **Chat menu for the bot:** participants now control the recording with clear commands in the BBB chat: `!rec pause`, `!rec resume`, `!rec stop` (end and keep), `!rec start`, `!rec delete`, `!rec status` and `!rec help`. German words work too (`!rec weiter`, `!rec löschen`, `!rec hilfe` …). The bot confirms every command in the chat, in German or English depending on the owner's language. The prefix is configurable (`bot.chatCommandPrefix`).
- **Pause instead of abort:** a paused recording stays one recording; nothing is recorded until it is resumed. In the video the pauses are cut out so picture and sound stay in sync. Pause and resume are also available on the Bots page and via the API.

### Improved
- **Delete only after confirmation:** `!rec delete` pauses the recording right away and only deletes it after `!rec yes` (within 60 seconds). Without confirmation the recording stays paused. Until now the keyword `STOPRECORDING` discarded the recording without asking, even when someone only wanted to pause. It still works but now asks as well.
- Every chat command takes effect exactly once and only when the message starts with it. Merely mentioning it in a sentence triggers nothing. Menu commands are left out of the recording's chat log.

## 1.7.0 – 2026-12-10

### Added
- **Webhook notifications:** when an analysis is ready or finally fails, a message goes to Mattermost, Slack, Microsoft Teams or your own script (JSON) in addition to the email. Admins set up an installation-wide target, and users can add their own under "Account". Unless explicitly allowed, only event, recording ID and link are sent; with a secret, calls are signed with HMAC. User targets are protected against internal addresses. (#40)
- **Summary for admins:** if analyses failed for good overnight and are not yet acknowledged, all admins receive an email (and the admin webhook a message) in the morning after the processing window, with a link to the processing overview. Each failure is reported only once. (#41)
- **Choose your notification channel:** under "Account", every user chooses whether to be notified by email, webhook, both or not at all. Anyone who had turned the emails off stays opted out. (#42)

### Improved
- The admin area can be opened directly on a tab, e.g. `/admin?tab=processing`.

## 1.6.0 – 2026-12-10

### Added
- **Email notifications:** when the analysis of a recording is ready or finally fails, its owner receives an email with a link to the recording – in German or English, depending on the account language. Admins set up sending via SMTP (Amazon SES works too), and every user can turn the emails off under "Account". (#4)
- **PDF export:** summary and transcript can be downloaded as PDF – also from the share view. Minutes can now be passed on to recipients without Word or a Markdown viewer. (#39)
- **Retention with a trash:** expired recordings first move to the trash and can be restored there until they are deleted for good (grace period configurable, 14 days by default). Recordings can be marked "Keep permanently"; the "Expiring soon" tab and a note in the list warn before deletion. (#10)
- **Info dialog:** the "Info" button at the top right explains what Meeting Recorder does, shows the running version and this changelog. A dot on the button points out a new version.

### Internal
- Automatic check (CI) of every push: backend tests, first frontend tests and frontend build. (#15)
- A backend test depended on the order of test classes (static storage state in FileStore) and failed occasionally; that state now belongs to each instance.

## 1.5.0 – 2026-11-26

### Added
- **Shares with edit rights:** a shared recording can now be shared for editing. Recipients may do everything except delete the recording or its video. (#38)
- **Leave shares:** recipients of a directly shared recording can remove it from their list. (#33)
- **Acknowledge failures:** admins can mark failed processing jobs as done. They leave the failure list and count; a retry clears the mark. (#35)
- **Automatic tags for bots:** bot templates and the start form take tags that every recording of the bot gets automatically. (#36)

### Improved
- Action buttons (share, delete, edit, download, copy) now carry the familiar icons. (#37)

## 1.4.0 – 2026-11-17

### Added
- **Guided screen recording:** the dialog walks through three steps – choose the source, check the audio, record. Sources are picked as cards: meeting on this computer, camera, or new **microphone only** (no screen share at all).
- The summary template can be chosen right when starting a screen recording, just like when uploading.

### Improved
- Language, timing and speaker detection are grouped under "More settings".
- Browser-specific audio hints: Safari and Firefox deliver no screen audio, Chrome/Edge on macOS only reliably for tabs; BlackHole suggested as a loopback device.
- Switching the source during a recording now sits behind a tidy "Switch source" menu.
- Screen recordings are always analysed by the AI; the checkbox for it is gone.

## 1.3.1 – 2026-11-11

### Added
- **Camera as picture source:** instead of a screen, window or tab, a camera can be recorded – including virtual cameras such as OBS – and switched to and from during a recording. This allows recording from inside a Remote Desktop session, for example.

### Improved
- The microphone picker explains that playback devices need a loopback device.

## 1.3.0 – 2026-11-10

### Added
- **ElevenLabs Scribe** as speech recognition provider: the whole recording in one pass, so speakers stay stable across segments; optional glossary keyterms, maximum speaker count, zero retention and EU endpoint.
- **Personal default template:** on the Templates tab a template can be set as your own default. It applies to every analysis without an explicitly chosen template.
- **Switch sources during a screen recording:** screen/window (Chrome/Edge) as well as microphone and system audio can be swapped mid-recording – without gaps, the file stays one continuous video.
- Level meter for every microphone in the device list, and muting the microphone during a recording.

### Changed
- The out-of-the-box default for analyses is now the "Free structure" template.

### Fixed
- Audio files too large for cloud speech recognition are split automatically instead of failing with "HTTP 413".

## 1.2.1 – 2026-11-09

### Added
- **Amazon Bedrock** as AI provider for summaries, smoothing and speaker names (including EU inference profiles).
- **Amazon Transcribe** as speech recognition: the whole recording in one job, so speakers stay stable. The shared glossary can be transferred as a Transcribe vocabulary.

## 1.2.0 – 2026-11-09

### Added
- **S3 storage** (or S3-compatible, e.g. MinIO) as an alternative to the local data directory; audio and video are streamed straight from the bucket, seeking included.
- **Single sign-on via OpenID Connect** (presets for Microsoft Entra ID, Google, Keycloak or any provider), managed under Admin → Authentication. Admin rights can follow a group or role claim.
- **"Detect automatically" template:** the AI first recognises the kind of recording (meeting, talk, interview, dictation …) and uses the matching template. (#34)
- **"Free structure (automatic)" template:** the AI designs the structure of the summary itself to fit the content. (#34)
- **Analyse again with a template choice** – also for older recordings. The new summary is added as another version.
- Slim Docker image without Chromium for running without bots (about 1 GB instead of 3.4 GB).

### Improved
- Built-in templates show a symbol in the selection and on the Templates page.
- "Customise analysis" shows the template actually stored instead of always "Meeting (default)".

*Version 1.1.0 was never released.*

## 1.0.0 – 2026-11-09

First official version under the name **Meeting Recorder** (Docker image `posiuke/meeting-recorder`).

### Changed
- The BigBlueButton integration is now optional and **off** by default (`BBB_ON`). Without it, bots, bot settings and the related API are hidden.
- The old image `posiuke/bbb-recorder` is deprecated and points to the new one.

## Pre-releases (August to October 2026)

Development state before the first official version.

### October 2026

#### Added
- **AI local or in the cloud:** the AI provider can be switched between your own server and the cloud, with a model picker right in the admin area.
- **Speaker diarization in the cloud** with stable speakers across the whole recording.
- **Speaker name suggestions:** from BigBlueButton's talking indicator and from introductions and forms of address in the conversation, to accept or dismiss.
- **Local users:** admins can create accounts and reset passwords.
- Admin settings with fitting input fields (yes/no, numbers with limits, choice lists) and validation while typing.

#### Fixed
- The bot no longer beeps into the meeting: its fake microphone is silent and is additionally muted after joining. (#30)
- Segment boundaries stay intact when the recorder rotates; no more unreadable short segments. (#31)
- Reloading the API page no longer ends in "401"; the page now lives at `/developer`, old bookmarks keep working. (#32)
- The API docs accordions open on a click anywhere in the header.

### September 2026

#### Added
- **Schedules for bot templates:** weekdays, start and end time, time zone – the bot joins and leaves the room automatically.
- **Summary template per bot template** and in the start form.
- **Anonymous stop link:** participants can discard the recording and send the bot out via a link in the recording notice.
- **Share bot templates** with people and groups; group management in the admin area.
- **Rename** a recording afterwards.
- Delete only the **video** of a recording – audio, transcript and summary stay.

#### Improved
- The bot ignores its own chat messages; BigBlueButton's activity check is confirmed automatically instead of via a chat message.

### August 2026

#### Added
- **Public and account-bound share links** with audio, video and transcript.
- **Template management** for your own analysis prompts.
- **Speech recognition language per recording**, including "detect automatically". (#9)
- **Download the transcript** – as Markdown or Word, smoothed or original; the summary as Word too. (#8)
- **Jump from the transcript into the recording:** a click on a line plays that moment. (#7)
- **Shared glossary** for the whole installation alongside the personal one. (#6)
- **Summaries as versions:** analysing again no longer overwrites anything; older versions can be made current again. (#13)
- **Model and temperature** per template and per recording.
- **Attach documents** (PDF, Office, text …) as context for the analysis. (#26)
- Personal bot templates.
- Recordings list with pages, filters (period, source, owner) and sorting.
- Processing queue in the admin area with retry of failed jobs.
- Progress display and "next step" on the recording page.
- User activity display in the admin area.
- Summary and transcript render tables, task lists and Mermaid diagrams.

#### Fixed
- Recordings no longer get stuck on "video is being processed". (#25)
- No more white screen when playing back from the transcript.
- No dead player for recordings without playable audio.
