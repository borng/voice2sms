# Changelog

All notable changes to Voice2SMS. Versions match the `v*` git tags; each tag
publishes the phone APK (and, from 1.5.0, the Wear OS companion APK) as a
GitHub Release.

## Unreleased

### Added

- **Telegram routes.** Settings can send a number's messages to a Telegram
  person or group instead of Google Voice. Voice2SMS opens the chat with the
  text in the message box; you tap Send. If Telegram is locked, it waits up to
  90 seconds for you to unlock it.
- Telegram groups use a stand-in contact with a 555-01xx number. Voice2SMS never
  texts those numbers through Google Voice.
- **Telegram chats from contacts.** A contact with a 555-01xx number and a
  `tg://openmessage` link in its website field opens that chat; it needs no line
  in the route list. Needs the Contacts permission.
- **Use Telegram for people on Telegram** (off by default) opens a contact's
  Telegram chat instead of texting, when Telegram has added that number to your
  contacts. It works when two contacts share the number. If Telegram can't open
  the person, the "Not sent" notice offers **Send as text**, which opens the
  message in Google Voice for you to send. Watch messages still go
  by SMS, and SMS buttons with no text still open Google Voice.
- **A message that doesn't reach Telegram is kept.** A notification holds it,
  ready to open again, until the text is in Telegram's message box. Watch
  messages to a routed number open in Telegram too, and their notifications say
  so.
- **SMS buttons with no text open in the Google Voice app too.** A contact
  card's or another app's SMS button sends only a number. Voice2SMS used to open
  its own page for those ("the message is empty"). Now it opens the person's
  conversation in Google Voice with an empty message box, and leaves anything
  you had already typed there alone. Google Voice 2026.12.13 ignores a share
  with no text, so Voice2SMS shares an invisible character and deletes it once
  the conversation is open.
- **Ready to type.** When Voice2SMS has filled in Google Voice, the cursor is
  at the end of the message box and the keyboard is up.

### Fixed

- **A message could fill in with the previous message's text.** If Google Voice
  took too long to open for one message, the next one, even to someone else,
  could show the first one's text in the box. It was never sent without a tap.
- **Opening SMS links in the Google Voice app works with Google Voice
  2026.11.29.** For some recipients Google Voice now stays on **New message**
  after the recipient is chosen instead of opening a conversation. Voice2SMS
  did not recognize that screen: after 4 seconds it cleared the text and opened
  its own page, and three of those in a row turned on "Google Voice changed".
  It now accepts the screen when it shows only your recipient and your text.
  Any other recipient, or more than one, is still cleared and opened in
  Voice2SMS.
- **Asking Gemini to text a number, not a contact, works.** Its card shows the
  number without a `+`, which Voice2SMS did not recognize: tapping **Send** did
  nothing, without a word. A number in the message can no longer be taken for
  the recipient of such a card. If a card can't be read for sure, or two are on
  screen, nothing is sent and a "Not sent" message says so.
- **No more false "You took over".** Voice2SMS could mistake the report of its
  own tap on **Next** for yours and stop filling in Google Voice.

## 2.1.1

Gemini: only a tap on Send sends.

### Fixed

- **Gemini's SMS card is recognized again.** Gemini 17.78 and later dropped the
  card title Voice2SMS looked for, so tapping **Send** on the card could send nothing.
  The card is now recognized by its Send button plus a line with the phone
  number.
- **A watch message is never sent twice by itself.** If the watch delivered the
  same request again after Voice2SMS had restarted, or (after heavy use) more
  than five minutes later, it was sent a second time. Voice2SMS now remembers
  each watch request on the phone, and shows a late repeat once as "Watch message
  may already be sent" for you to review.
- **Watch messages over the limit are shown.** One over the limit of 10 per
  minute was dropped; it now appears as "Watch message not sent", ready to
  review.
- **Text with `&` is no longer cut short.** "Salt & pepper" sent from Gemini's
  card went out as "Salt", and a `+` became a space.
- A message replaced by another while Google Voice was still loading now shows
  "Not sent" instead of disappearing.
- The watch's "Tap to send" notification no longer depends on the setting that
  hides "Sent" notifications, and is always taken down after the send.
- Voice2SMS no longer crashes on Android 7 when it creates the Google Voice
  screen.
- The app no longer declares that it needs a phone radio.

### Changed

- **A spoken "Yes" to Gemini no longer sends.** On current Gemini a spoken
  "Yes" closes the card exactly as Back or Home does, so Voice2SMS cannot tell
  them apart. The voice-confirm triggers (a 4-second watchdog, a Gemini
  notification, the card disappearing, an unidentified button click) are
  removed. Closing the card never sends; tap **Send** on the card instead.
  **Modify** still opens the text for review.
- **Send sends the card you see.** Tapping **Send** sends the recipient and
  text on the card at that moment, not one remembered from an earlier card, and
  sends nothing when the card on screen is not a text message. Voice2SMS reads
  only Gemini's own window for this.

## 2.1.0

Open SMS links in the Google Voice app, and a countdown with Undo before voice
auto-sends.

### Added

- **Open SMS links in.** Choose whether `sms:` links open in Voice2SMS's Google
  Voice screen or in the Google Voice app, in the setup wizard or in Settings →
  Default SMS app. With the app chosen, the Voice2SMS accessibility service picks
  the account and recipient in Google Voice and fills in the text; it never taps
  Send. If Google Voice cannot be driven, the message opens in Voice2SMS instead.
  After three such failures in a row from a changed Google Voice layout,
  Settings asks you to choose again.
- **Countdown with Undo.** Voice auto-sends (Gemini, the watch, call quick-reply)
  now wait 3 seconds, with Undo in a notification and on screen; Back also
  undoes. Settings → **Delay voice auto-sends** turns it off or sets 2, 3, 5 or
  10 seconds. Undo keeps the text for review and copies it to the clipboard.
- **Not sent** and **May not have been sent** notifications say why an auto-send
  stopped, also when Voice2SMS was closed before sending. Nothing is retried by
  itself.

### Changed

- "Sent to …" appears only after Send was clicked in Google Voice, not before the
  screen opens.
- The text of a pending auto-send and the new Google Voice app settings are
  excluded from Android backup and device transfer.

### Fixed

- Choosing **Modify** or **Edit** in Gemini no longer lets the unedited text be
  sent as well.
- Gemini's card for a number without a contact shows the number twice; the second
  copy is no longer taken as the message.
- A recipient that Google Voice shows only by name is recognized before an
  auto-send.

## 2.0.0

Send Later: schedule a text and have it sent through Google Voice. (Developed
as 1.6.0; released as 2.0.0.)

### Added

- **Send Later.** Schedule from the Google Voice app (an edge tab added by the
  Voice2SMS accessibility service) or from Voice2SMS's Google Voice screen. One
  sheet with rolling time slots, **Pick date & time**, **Hold if they text
  first** and an **If late** choice. A chip in the conversation and an
  **Upcoming** screen (Pending, Held, Recent) to change the time, cancel or
  send now.
- Exact alarms with a five-minute **last call** notification (Cancel, Edit,
  Send now); alarms are re-armed after a reboot, a time change or a time-zone
  change.
- At the send time only facts make it more careful: it holds when they replied
  or texted first, cancels when you already sent a similar text, and reminds
  you when it is too late, you are signed out of Google Voice, or there is no
  connection.
- Every scheduled send runs under an opaque "Sending scheduled message…" cover,
  also over the lock screen (the phone stays locked). Only a send seen in the
  conversation counts as **Sent**. There is no automatic retry: an unconfirmed
  send is held as "may have already sent" until you choose **Send anyway**.
- **A draft in the way.** If the conversation already holds a draft you typed,
  nothing is typed over it. A notification shows both texts and offers
  **Replace and send**, **Keep draft** or **Send both** (send the scheduled
  text, then put your draft back).
- **Names and numbers.** A message scheduled from a number gets the contact's
  name (with the optional Contacts permission); a number without a name is shown
  formatted, like (202) 555-0123.
- Optional notification access, so a reply holds a scheduled text as soon as it
  arrives.
- Setup wizard steps for Send Later and Battery; Settings → **Send Later** with
  live status rows; a battery warning at most once a day and an accessibility-off
  warning.
- New permissions, all for Send Later: `SCHEDULE_EXACT_ALARM`,
  `RECEIVE_BOOT_COMPLETED`, `ACCESS_NETWORK_STATE`, `READ_CONTACTS` (optional),
  `USE_FULL_SCREEN_INTENT`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.

### Changed

- **Auto-send only from Voice2SMS's own paths.** Gemini, the Wear companion and
  call quick-reply (`RESPOND_VIA_MESSAGE`) still auto-send. Another app that sets
  `force_auto_send` on an SMS intent now gets review mode: the message opens
  filled in and waits for you to tap Send.
- Gemini's hand-off to Voice2SMS is addressed to Voice2SMS only, and asks for
  an auto-send only while **Auto-send Gemini messages** is on.
- The Google Voice screen allows only `https://voice.google.com` to talk to the
  app, and only the page the app itself trusted (per-page secret).

### Security and privacy

- Scheduled messages are stored only on the phone (`sendlater.db`) and deleted
  30 days after they finish; Send Later's data and its on/off switch are
  excluded from Android backup and device transfer, so a restored phone starts
  with Send Later **off**.
- Every Send Later notification action (Send now, Send anyway, Cancel,
  Snooze 1 h, Keep draft, Replace and send, Send both) needs an unlock on the
  lock screen. Send Later notifications are marked private.
- A scheduled send types only into the conversation it was scheduled for, and
  never takes over the screen from a Gemini, Wear or quick-reply send that is
  still running.
- Release builds log no message text, names or numbers.

## 1.5.1

- Incoming carrier SMS are saved to the system message store and shown as a
  heads-up notification (previously they were dropped while Voice2SMS was the
  default SMS app). New **Incoming SMS notifications** setting.
- The manifest declares the SMS permissions so the default-SMS role can grant
  them.
- Global auto-send rate limit (10 sends per minute) across Gemini, Wear and
  `RESPOND_VIA_MESSAGE`.

## 1.5.0

- Wear OS companion APK: "Hey Google, text …" on the watch sends through Google
  Voice on the phone via the Wearable Data Layer.
- "Sent via Google Voice" notification on auto-sends.
- Settings build stamp (version, build code, git SHA, date).

## 1.4.0

- GitHub Actions CI and a release pipeline gated on tests; Dependabot.
- Fix an SMS-intent crash on malformed URIs; WebView race guards.
- JVM source-safety test suite.

## 1.3.0

- GBoard sticker and image input in the WebView; Enter inserts a newline;
  foldable screen handling.

## 1.2.0

- Static-analysis fixes (singleTask, UI thread safety, a memory leak) and
  hardening for a public repository.

## 1.1.0

- Gemini integration: an AccessibilityService routes Gemini's SMS through
  Google Voice (Send button, Modify/Edit, voice "Yes"); setup wizard.

## 1.0.0

- Initial release: SMS intent handling through the Google Voice web UI in a
  WebView, direct Angular chip creation, auto-send, dark mode.
