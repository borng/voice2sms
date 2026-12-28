# Google Voice probe dumps (native-compose fixtures)

Raw accessibility-tree dumps from a debug probe on a Galaxy S22 with Google Voice 2026.11.08 (versionCode 4051257), taken 2026-12-04. All personal text is masked: each word that isn't UI chrome is `<wN>` (N = letters), every digit is `9`, and the number after a quoted value is the ORIGINAL length. Tests that need matching names or numbers build synthetic variants from these.

Format, one node per line, indented one space per depth under a `WINDOW` header:
`<class> id=<viewId|null> [text="…"(len)] [desc="…"(len)] [tip=…] [pane="…"(len)] [flags: CLICK EDITABLE FOCUSED INVISIBLE unimportant SCROLL …] b=[l,t][r,b] acts=[hex action ids,] [coll=rows]`
`acts` lists AccessibilityAction ids in hex: `10` = ACTION_CLICK, `200000` = SET_TEXT. A node marked `CLICK` without `10` in `acts` is disabled (e.g. "Next" before a recipient is picked).

| File | Screen |
|---|---|
| share_account_chooser.txt | share route step 1: SelectAccountActivity (3 accounts + "… more…") |
| share_select_conversation.txt | step 2: root pane "Select conversation", Compose list (never read), footer `positive_button` "New conversation" |
| share_newmsg_settext.txt | step 3: New message after ACTION_SET_TEXT of the digits on To: one suggestion row |
| share_newmsg_picked.txt | step 3 after the suggestion click: chip, empty To, "Next" parent now has ACTION_CLICK |
| share_thread_after_next.txt / share_share_into_thread.txt | step 4: the thread with the shared body in the composer (root pane still "Select conversation") |
| launcher_newmsg.txt, launcher_newmsg_unknown.txt | New message from the launcher route (root pane "Messages"); unknown number gives "Send to (…)" |
| launcher_share_thread.txt, launcher_new_thread_rawnumber.txt | threads (contact / raw number) |
| share_new_compose_group.txt | step 4 on Google Voice 2026.11.29 (versionCode 4068905, S22, 2026-12-17) when the recipients have no conversation yet: still "New message", recipient chips in To, the shared body in the composer, no Next. Captured with two recipients; `NcFixtures.newCompose` drops the second chip. Back goes to the picker, then Select conversation, then out (three Backs) |
