## TipVoice 0.1.38 — automatic fa/az detection (device)

Prerequisite: both packs downloaded (فارسی en-fa and ترکی tr-az), manual
language set to فارسی.

1. Install 0.1.38 over 0.1.37 (same signing, settings/profiles kept).
   Settings → زبان گفتار: «تشخیص خودکار زبان» exists and is OFF. Dictate a
   Persian sentence and an Azerbaijani sentence: both behave exactly as
   0.1.37 (manual only) — regression check.
2. Turn «تشخیص خودکار زبان» ON: the detection model downloads (~4 MB) and
   the card says «مدل تشخیص دانلود شده است.». Manual language stays فارسی.
3. Telegram message field, normal voice, Persian sentence (3+ seconds,
   e.g. «امروز هوا خیلی خوبه، می‌خوام برم بیرون قدم بزنم»): inserts as
   Persian, correct script.
4. Same field, Azerbaijani sentence (3+ seconds, e.g. «ana, halın necədir,
   nə xəbər, bu gün hava çox yaxşıdır»): inserts in Perso-Arabic script
   (no Latin letters), even though manual language is still فارسی.
   Settings still shows فارسی selected afterwards.
5. Short mixed take (under ~1 second, e.g. just «سلام» or «هارداسان»):
   stays with the manual language (Persian) — no wild switch.
6. Turn the toggle OFF again and dictate Azerbaijani: manual behavior
   (Persian pack) returns, exactly like step 1.
7. Pack-missing case (optional): delete the tr-az pack, toggle ON, dictate
   Azerbaijani: stays Persian (no crash, no error toast), log shows
   `decision=pack_missing`.
8. Copy the diagnostic report after steps 3-4: `autoDetectLanguage=true`
   and `lid auto manual=fa detected=… p=… decision=…` lines, no user text.

## TipVoice 0.1.37 — quiet-voice rescue (device)

1. Install 0.1.37 over 0.1.36 (same signing, settings/profiles kept).
2. Same Telegram message field as the 0.1.36 failure, on-device Persian,
   normal voice: tap the bubble, speak a sentence, pause — text inserts,
   no «صدایی شنیده نشد» toast.
3. Same field, deliberately quiet voice (phone at arm's length, soft
   speech): dictation still inserts; live preview may lag the final text.
4. Tap the bubble and stay silent ~5 s, then tap again: Persian toast
   «صدایی شنیده نشد؛ نزدیک‌تر یا بلندتر بگو و میکروفون را چک کن.» and
   nothing inserted (silence must not hallucinate).
5. Copy the diagnostic report after steps 2-3: `effects=none`, VAD line
   threshold well under 350 in a quiet room, trim line shows peak/rms/
   vadBar, `normalize` line present when the take was quiet; no user text.

## TipVoice 0.1.36 — accessibility/bubble hardening (device)

1. Install 0.1.36 over 0.1.35 (same signing, settings/profiles kept);
   dictate Persian as usual — unchanged.
2. Settings: the «زنده نگه داشتن حباب روی شیائومی» card is visible;
   «شروع خودکار» opens MIUI autostart (or app settings), «باتری بدون
   محدودیت» opens battery settings. Turn autostart on, battery to
   no restrictions, lock TipVoice in Recents.
3. Break it on purpose: turn «درج متن TipVoice» accessibility OFF, wait
   ~2 minutes with the bubble on — no repair notification (disabled is a
   user choice); bubble stays visible. Turn it back ON: dictation works.
4. Simulate the witness: with accessibility ON, force-stop TipVoice from
   system settings, then open a keyboard in Telegram — bubble should
   reappear (boot/task restart or tap-to-start notification), or within
   ~2 minutes ONE Persian repair notification arrives; tapping it opens
   accessibility settings; toggle off/on restores dictation and the
   notification clears.
5. Reboot the phone: bubble returns by itself or via the tap-to-start
   notification; no repeated notifications.
6. Copy the diagnostic report: `accessibilityHistoryTotal` line present
   with totals/lastHealth; no user text anywhere.

## TipVoice 0.1.35 — optional own-server mode (device)

1. Install 0.1.35 over 0.1.34; dictate Persian as usual — on-device,
   unchanged, no server involved.
2. Settings → Profiles → New → "Or your own server" → pick a preset.
   The new profile must appear disabled, dictation must still work
   on-device, and server fields show only inside that profile.
3. Without entering any real server: leave URL empty (save must stay
   blocked/disabled), then delete the profile. Dictation still fine.
4. Optional error-fallback check: save a server profile with a
   placeholder unreachable URL (e.g. https://stt.example.com), make it
   active, dictate one Persian sentence — after the server error the
   text should still be inserted from the on-device pack, and the log
   shows `server-fallback outcome=on-device-ok`. Switch back to the
   Persian on-device profile afterwards.
5. Real-server test only when Armin provides his own server; never
   commit its URL or keys.

## TipVoice 0.1.34 — endpoint/speculative latency (device)

1. Install 0.1.34 over 0.1.33; design unchanged.
2. Complete Persian sentence, silence slider 3 s: recording ends ~1.35 s
   after speech ends (`requiredSilenceMs=1350`, `speculativeActive=true`,
   `speculative start … triggerMs=500`, hit/hit-wait), insert right after;
   speechEndToInsertEstMs well below 0.1.33's 3124/3711.
3. Thinking pause ending «و»/«که»: recording must NOT cut at ~1.35 s;
   resume and finish — full text inserted (`speculative discarded …
   wastedMs=` if a decode had started, triggerMs=900 after incomplete).
4. Short utterance (~1-2 s speech): `speculative start` line present
   (0.1.33 dictation 2 had none); very short (<0.5 s speech) logs
   `speculative skip reason=short-speech`.
5. First preview: `firstPreviewSpeechRelativeMs` ~0.9-1.1 s regardless of
   how long after tapping speech starts; queuedPeak at most 4.

## TipVoice 0.1.33 — root-cause log fixes (device)

1. Install 0.1.33 over 0.1.32; design unchanged.
2. Long Persian dictation into an empty field: report shows version
   0.1.33 (133), `decision path=set_text reason=no-caret-empty-field`
   (or `path=paste` with a known caret), no failed paste attempts,
   `speculative start/done/hit` lines, smaller insertMs and
   speechEndToInsertEstMs than 0.1.32's 573 / 4120, queuedPeak at most 4,
   both VAD lines complete with `thresholdPeak=`.
3. Silence slider 3 s: a finished sentence ends ~2.7 s, a thinking pause
   or unfinished ending waits the full 3 s; first live preview ~0.9 s
   after speech starts (`live first-preview` line).
4. Resume speaking after a >0.7 s pause mid-dictation: recording must
   continue and the final text must include everything
   (`speculative discarded reason=speech-resumed`).

## TipVoice 0.1.32 — log fixes (device)

1. Install 0.1.32 over 0.1.31; design unchanged.
2. Long Persian dictation: report shows version 0.1.32 (132),
   `stuckPoint: none detected`, `errors: none recorded` after a
   successful insert, `paste attempt=` lines, ideally `path=paste`,
   smaller `speechEndToInsertEstMs` than 0.1.31's 3814, full VAD line
   with `softTailMs=` value, queuedPeak below 7.
3. Silence slider 3 s: finished sentence ends ~2 s, thinking pause
   ending «و/که» waits the full setting.

## TipVoice 0.1.31 — log fixes (device)

1. Install 0.1.31 over 0.1.30; design must look exactly like 0.1.30.
2. Dictate a long Persian sentence beside Gboard: first live preview
   should appear sooner, text inserted whole-decode, and the diagnostic
   report should show `liveFinishSkipped=true`, a smaller
   `speechEndToInsertEstMs` than 0.1.30's ~3404, and `path=paste`.
3. Thinking pause mid-sentence ending in «و/که» with silence slider at
   3 s: recording must not cut at ~1.35 s; a clearly finished sentence
   ends around 1.5 s of silence.
4. Dictate into a field that already has text with the caret in the
   middle: existing text preserved, dictated text lands at the caret
   with correct spacing.
5. Accessibility tab right after opening the app: no repair-card flash
   while connected; «درستش کن» opens TipVoice's own toggle page (or the
   list) once, double-tap does not stack settings.
6. Diagnostic report: version 0.1.31 (131), `serverProfile=none`,
   no whisper/LLM defaults, no dictated text.

## TipVoice 0.1.30 — exact Stitch design (device)

1. Install 0.1.30 over 0.1.29. The app must open on the Stitch home:
   logo disc + TipVoice + «ساخته TipsTopNetwork» + «آماده» pill (or
   «نیازمند توجه» if accessibility is not connected), then the exact
   cards — حباب شناور, زبان گفتار (فارسی (پیش‌فرض) selected,
   آذربایجان تورکجه‌سی), زمان مکث سکوت slider, تشخیص هوشمند پایان
   جمله, توقف خودکار در سکوت, محافظت از فیلدهای حساس — and the
   five-tab bar تنظیمات / دسترسی / بسته‌ها / تشخیص / درباره. Judge it
   against the approved preview; nothing may be clipped or recolored.
2. Every tab in Persian and English, light and dark: دسترسی (segment
   must show the real state with its matching card; «درستش کن» opens
   system accessibility settings), بسته‌ها (real pack sizes/state,
   download/cancel/retry/remove, real storage used, other packs under
   «بسته‌های دیگر»), تشخیص («گزارش تشخیصی برای آنا» copy/share/save,
   real version/device/pack, live log, no dictated text), درباره
   (real version, update check opens the official download in the
   browser only when a newer version exists).
3. «امکانات بیشتر / More» on home: profiles/own-server/cleanup, files
   (transcribe one file, manual language only), history, dictionary,
   snippets, styles, cleanup rules, backup export/import, bubble
   appearance — all must still open and work; back returns to home.
4. Bubble beside Gboard: ready disc with blue halo; tap and dictate
   «کی میای تقریباً» — listening card «در حال گوش دادن...» with live
   preview, then «در حال تبدیل دقیق متن...», then «متن با موفقیت درج
   شد» and the text inserted exactly as 0.1.29 (whole-decode). Long-
   press: exact «تغییر سریع زبان حباب» card, switch to Azerbaijani,
   dictate «آنا حالین نئجه‌دی، نه خبر؟» (Perso-Arabic script), switch
   back to Persian. No automatic choice and no Istanbul Turkish
   anywhere.
5. Pending/error: with accessibility disconnected, tap the bubble —
   repair card, no recording. If a pending card appears it must read
   «متن آماده است اما درج نشد» with «دوباره درج کن» / «کپی متن».
6. Send the diagnostic report: version 0.1.30 (130),
   `final source=whole-decode outcome=success`, no dictated text.
   Real look/feel only proven here.

## TipVoice 0.1.29 — accessibility recovery (device)

1. Install 0.1.29 over 0.1.28; dictation, whole-decode final text,
   design and manual language switch must behave exactly as before.
2. Simulate enabled-but-not-connected: in system settings turn
   «درج متن TipVoice» off, force-stop TipVoice (or update/reboot), turn
   it back on only if the phone leaves it unbound — or simply turn it
   off for the disabled variant. Tap the bubble in a text field:
   recording must NOT start; a Persian card «درج متن وصل نیست» must
   appear with the off/on steps and a «درستش کن» button.
3. Tap «درستش کن»: system accessibility settings must open (TipVoice's
   own page on Android 14+, the list otherwise). Toggle
   «درج متن TipVoice» off and on, return to the text field: the card
   must close by itself and the next bubble tap must dictate and insert
   normally. Log must show `repair card shown`, `accessibility
   connected ... reconnect=...`, `reconnected pendingChars=...`.
4. Pending: with accessibility disconnected, confirm no new dictation
   is produced; if a pending card from before exists, it must explain
   why it waits and offer «درستش کن» next to «درج دوباره»/«کپی متن» —
   never a silent loop. After reconnect, pending text for the same app
   must insert by itself; unknown-target text must stay on the card
   until «درج دوباره» in the chosen field.
5. Open the app while disconnected: settings top (and onboarding step
   2) must show the repair card/text, never a green granted tick.
6. Send the diagnostic report: it must show
   `accessibilityConnects=`/`accessibilityDisconnects=` and the a11y
   lifecycle lines, with no dictated text anywhere.

## TipVoice 0.1.28 — whole-decode final text (device)

1. Install 0.1.28 over 0.1.27; bubble, design and manual language switch
   must behave exactly as before (Persian default, Azerbaijani manual).
2. Persian, dictate exactly: «کشتم شپش شپش‌کش شش پا را» — «شپش» must not
   come back as «شیپیشه». Send said-vs-inserted.
3. Persian, dictate exactly: «شب یلداست باید برقصیم، با هم بریم برقصیم و
   بچرخیم و برقصیم و بچرخیم و باز هم برقصیم» — every «برقصیم» must stay
   «برقصیم» (not «برقزیم») and «باز هم» must not become «بار هم».
4. One ordinary Persian sentence («کی میای تقریباً») and one Azerbaijani
   sentence after a manual switch («آنا حالین نئجه‌دی، نه خبر؟», Perso-Arabic
   script), then switch back to Persian.
5. Send the diagnostic report: each take must log
   `final source=whole-decode outcome=success` (never `live-fallback`
   unless the whole decode was empty/failed) and note the
   speech-end-to-insert wait — the whole decode may add roughly
   0.3-1.8 s versus 0.1.27; real accuracy/speed only proven here.

## TipVoice 0.1.27 — diagnostic report for Ana (device)

1. Install 0.1.27 over 0.1.26; dictation must behave exactly as before.
2. Settings → «گزارش تشخیصی برای آنا»: one tap copies the report and opens
   the share sheet. Paste it to Ana; it must show version 0.1.27 (127),
   device/Android, pack statuses, accessibilityEnabled and
   accessibilityServiceConnected as separate values, masked URLs, and no
   dictated text, token or password anywhere.
3. Settings → «ذخیره فایل گزارش تشخیصی»: save
   `tipvoice-diagnostic-report.txt`; its content must match the copied report.
4. Regression: dictate one Persian sentence («کی میای تقریباً») with the
   bubble; insertion, speed and spelling must be unchanged from 0.1.25/0.1.26.

## TipVoice 0.1.26 — Play Protect audit (device)

1. Install 0.1.26 (ideally a fresh install on a phone without TipVoice, or
   uninstall first) and note exactly what Play Protect shows: no warning,
   "unknown app" info, or a blocked/harmful warning — screenshot the text.
2. Dictate one Persian sentence with the bubble; insertion must work as in
   0.1.25. Long-press switch to Azerbaijani and back.
3. Settings → Update → Check: if a newer version exists, the button must open
   the official download in the browser (no in-app download/install).

## TipVoice 0.1.25 — manual Persian/Azerbaijani only (device)

1. Update to 0.1.25. If the previous version was on automatic
   فارسی/آذربایجانی, the app must open on manual Persian.
2. Settings → زبان دیکته shows exactly two choices: فارسی and
   ترکی آذربایجانی (خط فارسی). No automatic choice anywhere.
3. Long-press the bubble: the card shows the same two rows only.
4. Persian: dictate «کی میای تقریباً» — Persian text, log profile
   فارسی آفلاین / pack=en-fa, no auto-lang/auto-seg/speculative lines.
5. Switch manually to Azerbaijani, dictate «آنا حالین نئجه‌دی، نه خبر؟» —
   Azerbaijani in Perso-Arabic script, log pack=tr-az only.
6. Switch back to Persian and dictate again; file transcription dialog
   defaults to Persian and offers no Auto chip.
Send said-vs-inserted plus the log; real speed/accuracy only proven here.

## TipVoice 0.1.24 — short auto-mode language decision (device)

1. Update to 0.1.24, automatic فارسی/آذربایجانی, both packs.
2. After an Azerbaijani take, dictate short Persian «کی میای تقریباً» —
   must insert Persian, log `auto-lang ... winner=fa` with fa `lex=`
   clearly above az `lex=`.
3. Mirror: after Persian, short Azerbaijani «آنا حالین نئجه‌دی، نه خبر؟»
   three times — must stay Azerbaijani.
4. Long Azerbaijani take (~15 s) and one mixed Persian+Azerbaijani take.
   Send said-vs-inserted plus the log; real accuracy only proven here.

## TipVoice 0.1.23 — language-decision architecture fix (device)

1. Update to 0.1.23, automatic فارسی/آذربایجانی, both packs. Dictate a long
   Azerbaijani take (~15 s, several sentences): it must insert Azerbaijani
   (Perso-Arabic script), and the log must show `auto-seg index=... winner=az
   faScore=... azScore=...` per segment with NO `auto-seg rejected` line.
2. One mixed take: Persian sentence then Azerbaijani sentence in a single
   recording — each part in its own language, joined with a sentence stop.
3. Pure Persian take right after Azerbaijani and back; short greeting
   «آنا حالین نئجه‌دی، نه خبر؟» three times. Send said-vs-inserted plus the
   log; real accuracy/speed only proven by this device test.

## TipVoice 0.1.22 — empty-decode root fix (device)

1. Update to 0.1.22, automatic فارسی/آذربایجانی, both packs. Dictate a
   Persian sentence: it must insert fast (finalPass well under the 0.1.21
   2306 ms) and the log must show `empty-decode pack=tr-az codes=az ...
   reason=blank-on-speech` with NO `empty-retry` lines.
2. Dictate «یاخچی، کیبوردون تازه نسخه‌سیندن تست ائلییرم» — must insert
   یاخچی/تازه نسخه‌سیندن/تست (not یاغچی/تزه نوسخسیندن/تئز‌تئز), Azerbaijani
   in Perso-Arabic script, no Istanbul forms, no Latin letters.
3. Short greeting three times, short Persian right after Azerbaijani and
   back, one mixed fa+az take. Send said-vs-inserted plus the log; real
   accuracy/speed only proven by this device test.

## TipVoice 0.1.21 — Tabriz/Urmia Azerbaijani (device)

1. Update to 0.1.21, automatic فارسی/آذربایجانی, both packs. Dictate
   «آنا نئجه‌سن؟ نظرین کیبورد قشنگ ایشلییر» — must insert نظرین/کیبورد/قشنگ
   (not نزریین/کیبور/قشه), Azerbaijani in Perso-Arabic script.
2. Short greeting «آنا حالین نئجه‌دی، نه خبر؟» three times; short Persian
   right after Azerbaijani and back; one mixed fa+az take. No Istanbul
   forms, no Latin letters.
3. Log: check `empty-retry pack=tr-az variant=...` if a decode comes back
   empty, and `one-pack-failed failed=... prior=...` must keep the prior
   language. Send said-vs-inserted plus the log; real accuracy only proven
   by this device test. Note: tinyasr has no pure-az pack, so the tr-az
   file stays (internal tr model not removed) but nothing in the app
   offers or selects Istanbul Turkish.

## TipVoice 0.1.20 — short Azerbaijani takes (device)

1. Update to 0.1.20, automatic فارسی/ترکی, both packs. Dictate the short
   Azerbaijani greeting three times («آنا، حالین نئجه‌دی، نه خبر؟»). It must
   insert Azerbaijani in Perso-Arabic script, no «هالته تؤرجه» / «ایجادینا»
   garble. Log must show `winner=az`, `faSource=`/`azSource=` as
   whole-speculative or whole-retry — NEVER `priorSource=live-final`.
2. Short Persian right after Azerbaijani («من الان به خانه می‌روم») must still
   flip to Persian; short Azerbaijani after Persian must flip back.
3. «آنا ایندی تزه کیبوردنان سنه دانیشیرام» — کیبوردنان must stay one word.
4. Mixed fa+az take, thinking pause «و/که», long take manual stop + pending,
   manual فارسی/ترکی unchanged. Send said-vs-inserted plus the log; real
   accuracy only proven by this device test.

## TipVoice 0.1.19 — segment-level automatic fa/az (device)

1. Update to 0.1.19, automatic فارسی/ترکی, both packs. Dictate ONE take with
   a Persian sentence, a short pause, then an Azerbaijani sentence
   («خب آنا با نسخه جدید دارم باهات صحبت می‌کنم. سن حالین نئجه‌دی، هارداسان؟»).
   Both parts must come out in their own language, Azerbaijani in
   Perso-Arabic script, no Latin letters, no Persian-mangled tail. Then the
   reverse order (Azerbaijani first, Persian second). Log must show
   `auto-seg index=0 winner=...` / `index=1 ...` lines and
   `auto-lang segments=2 winners=fa,az` (or az,fa), small
   `speechEndToInsertEstMs`.
2. Pure Persian and pure Azerbaijani takes, and a short 2-3 word aside in
   the other language mid-take: no spurious language flip.
3. Thinking pause ending on «و»/«که» ~2 s must not cut off; long automatic
   take with manual tap and leaving mid-processing (pending) unchanged.
4. Manual فارسی/ترکی unchanged. Send said-vs-inserted plus the log; real
   accuracy only proven by this device test.

## TipVoice 0.1.18 — whole-decode quality in automatic mode (device)

1. Update to 0.1.18 (in-app update or the release APK), automatic فارسی/ترکی,
   both packs. Dictate alternating full Persian and pure Azerbaijani
   («نه وار، نه یوخ، نئجه‌سن، هارداسان؟») sentences. Spelling must be at
   whole-decode quality and letters must NOT mix: no Latin letters in either
   output, Azerbaijani in Perso-Arabic script, Persian with می‌/ها corrections.
   Log must show `priorSource=whole-speculative otherSource=whole-speculative`,
   `winnerSource=whole-speculative`, small `postEndpointDecodeMs`, and
   `margin=`/`usedPrior=` in the auto-lang line.
2. Short automatic sentences (2-3 words, both languages) and one mixed
   sentence; send what you said vs what was inserted plus the log.
3. Complete sentence should now stop after ~1.5 s of silence (log
   `trailingActualMs` near 1500, `speechEndToInsertEstMs` near 1700-1900);
   thinking pause ending on «و»/«که» for ~2 s must still not cut off.
4. Long automatic take (~15 s) with manual tap, and leaving to the home
   screen mid-processing (pending insert) — no regression from 0.1.17.
5. Manual فارسی/ترکی unchanged. Real accuracy/latency only proven by this
   device test and log.

## TipVoice 0.1.17 — pending retry + periodic checkpoints (device)

1. Update to 0.1.17 (in-app update or the release APK), automatic فارسی/ترکی,
   both packs. In Google Messages dictate a LONG automatic take (~15 s,
   Persian or Azerbaijani), tap the bubble to stop manually, and immediately
   close the keyboard / go to the home screen while it processes. If the
   insert fails, the pending card must appear; go back to Google Messages and
   tap the text field — the text must insert BY ITSELF within a second or
   two, no «درج دوباره» tap. Log: `pending auto-retry reason=focus-return
   inserted=true`. It must never insert into the launcher or another app.
2. Same long take, stay in Messages: manual tap must now finish fast. Log
   must show `speculative=hit stopReason=manual-tap segments=...` with small
   `tailDecodeMs`/`postEndpointDecodeMs`, not a multi-second finalPass.
3. Short automatic sentences (pure Azerbaijani greeting + a Persian one)
   still insert correctly; thinking pause ending on «و»/«که» still does not
   cut off. Manual فارسی/ترکی unchanged.
4. Send the log plus what you said vs what was inserted. Real latency and
   accuracy are only proven by this device test.

## TipVoice 0.1.16 — speculative decode + faster endpoint (device)

1. Update to 0.1.16, keep automatic فارسی/ترکی with both packs. Dictate the pure
   Azerbaijani sentence «نه وار، نه یوخ، نئجه‌سن، هارداسان؟» and a full Persian
   sentence, alternating. Insertion should now come roughly 1.5 s of silence
   after you stop, not ~3.2 s. Send the log: it must show
   `speculative=hit`, `savedMs=...`, `priorSource=live-final`,
   `otherSource=speculative`, small `postEndpointDecodeMs`, and
   `speechEndToInsertEstMs` in the metrics line.
2. Thinking pause: dictate, pause mid-sentence ending on «و»/«که» for ~2 s, then
   continue. It must not cut you off, and the log should show
   `speculative invalidated reason=speech-resumed` with the full sentence inserted.
3. Mixed sentence: «نه وار، نه یوخ، نئجه‌سن، هارداسان؟ چه خبر؟ چیکار می‌کنی؟
   کجایی؟» — send what was inserted vs what you said (greeting fixes + scoring
   calibration).
4. Turn «مکث تطبیقی» off: fixed maximum silence wait exactly as before.
5. Manual فارسی and manual ترکی still insert as before. Real latency/accuracy
   are only proven by this device test and log.

## TipVoice 0.1.15 — automatic fa/az + adaptive pause (device)

1. First the manual Turkish test still owed from 0.1.14: select
   ترکی آذربایجانی manually, dictate 2-3 Urmia Azerbaijani sentences, send
   the log plus what you said and what was written.
2. Update to 0.1.15. Settings → «زبان دیکته» must offer فارسی /
   ترکی آذربایجانی / خودکار فارسی/ترکی. With both packs installed select
   خودکار; long-press the bubble: the card must show the same three rows.
3. In automatic mode dictate, alternating: a full Persian sentence, a full
   Azerbaijani sentence, a short one (2-3 words) in each, and one mixed
   Persian/Turkish sentence. Live text may show the previous language while
   speaking (provisional); the inserted text must be the right language and
   Azerbaijani must be Perso-Arabic script. Send the log (it has numeric
   auto-lang scores, no text) plus what you said vs what was inserted.
4. Adaptive pause: dictate a complete sentence and stop — insertion should
   come after roughly 1.2-1.8 s of silence, not 3.3 s. Then dictate with a
   thinking pause mid-sentence (end on «و» / «که», wait ~2 s, continue): it
   must not cut you off. The log's vad line shows endpoint=adaptive_eou or
   trailing_silence with requiredSilenceMs and eouP.
5. Turn «مکث تطبیقی» off in Settings: behaviour must return to the fixed
   maximum silence wait exactly as before.
6. Accuracy (short/mixed/Urmia) and real latency are only proven by this
   device test and log; do not judge from the build alone.

## TipVoice 0.1.14 — pack download mirrors + resume (device)

1. Update to 0.1.14. Delete the tr-az pack first if installed (Settings →
   language packs), then in the «زبان دیکته» card tap
   «دانلود پک ترکی آذربایجانی» on your Iranian connection. The progress line
   must show percent, active source (Google Drive first) and live speed.
2. Midway, tap «لغو دانلود»: it must show the kept partial percent and
   «ادامه دانلود پک ترکی». Tap resume: progress must continue from the kept
   percent, not restart from 0.
3. If a source is slow or drops, the source label may switch to GitHub by
   itself and the download must still finish and verify (pack becomes ready).
4. Repeat once for the Persian en-fa pack if you can (delete + download):
   same source/speed/resume behaviour.
5. Dictate one Azerbaijani and one Persian sentence; send the log plus how
   long the pack download took and on which connection (Shatel/Irancell/Wi-Fi).
   Speed in Iran is only proven by this test.

## TipVoice 0.1.12 — Play Protect install fix (target phone)

## TipVoice 0.1.13 — Azerbaijani Turkish in Perso-Arabic script (device)

1. Update to 0.1.13. In Settings, the «زبان دیکته» card must offer فارسی and
   ترکی آذربایجانی (خط فارسی). Tap «دانلود پک ترکی آذربایجانی (tr-az)» and
   watch progress; cancel once and restart the download to prove both work.
2. Select ترکی آذربایجانی. Long-press the bubble next to Gboard: the card must
   show the same two languages with ترکی آذربایجانی checked.
3. Dictate in Urmia Azerbaijani: «سلام، نئجه‌سن؟» then «من آذربایجانلی‌یام،
   اورمیه‌دنم» then a longer everyday sentence with numbers. The live card and
   the inserted text must both be Perso-Arabic script — no Latin letters.
4. Switch back to فارسی from the bubble card and dictate one Persian
   sentence; Persian cleanup (می‌/نمی‌, punctuation) must behave as before.
5. Files tab: transcribe a short Azerbaijani voice note with the Azerbaijani
   profile/language; the transcript must be Perso-Arabic script.
6. Send the log plus the exact inserted texts. Accuracy for the Urmia dialect
   is only proven by this test; the pack is standard Azerbaijani.

1. On the phone where Play Protect blocked 0.1.11, scan the same QR / open the
   same Drive link again (the file behind it is now 0.1.12) and install.
2. If Play Protect still blocks with only «متوجه‌ام»: Play Store → profile →
   Play Protect → settings gear → turn off «Scan apps with Play Protect»,
   install TipVoice, then turn it back on immediately.
3. Open TipVoice, grant microphone + overlay + accessibility («درج متن
   TipVoice» — the description must say it only inserts dictated text and
   never reads/stores/sends other screen content), dictate one sentence into
   any text field, and send the log.

## TipVoice 0.1.11 — branch 7: offline audio-file transcription (device)

1. Update to 0.1.11 (the app should announce it on open); confirm version
   0.1.11. Open the «فایل‌ها» tab: it must say transcription runs on this
   phone, offline, with nothing uploaded.
2. Tap «رونویسی فایل صوتی», pick a real voice note (m4a/ogg/opus from a
   messenger is ideal), keep the offline Persian profile and fa language,
   tap «شروع». Watch decode progress, then segment text appearing live with
   «رونویسی N از M» progress; the bubble/dictation must stay unaffected.
3. Midway, tap «لغو» once: the job stops as cancelled without a crash, then
   «ادامه» resumes from the finished pieces. Let it finish.
4. Edit one segment, then copy, share, and export TXT; check the exported
   text matches. Copy the live log: `[file] start format=...`,
   `[file] decoded durationMs=... segments=...`, `[file] done ...` must be
   present with no file name, path or transcript text in the log.
5. Pick a tiny/empty or unsupported file once: a clear Persian error must
   show, with no crash. Branch 7 stays in progress until this device test
   passes; server mode has not started.

## TipVoice 0.1.10 — longer pause, monotonic stable head, bubble flicker (device)

1. Update to 0.1.10 (the app should announce it on open); confirm version 0.1.10 and
   that Settings shows «مهلت سکوت پیش از درج» at 3.0 s unless you changed it yourself.
2. Dictate a long Persian sentence (20+ s) with a 1 s pause and later a 2 s pause in
   the middle, speaking the tail quietly; dictation must not cut, then go silent and
   check it inserts itself after about 3 s. Copy the log: `trailingSilenceMs=3000`,
   `stableWords=` only rises and equals `settledWords=`, `softTailMs=` may be > 0.
3. Telegram: open Saved Messages, tap the message field, tap the bubble once, say a
   Persian sentence with «نقطه», pause mid-sentence, go silent without tapping again;
   check auto-insert and copy the log (`inserted=true`).
4. Firefox: open without tapping a field — no bubble. Tap the address/search field:
   bubble appears and stays without hide/show flicker; dictate a short phrase and
   check insertion. Switch to another app and close the keyboard: bubble collects.
   Copy the log. Branches 3 and 4 are not complete until these pass on device.

## TipVoice 0.1.7 — monotonic stable head, batched live queue, auto update check (device)

1. Update to 0.1.7 (in-app update or the latest release APK); confirm version 0.1.7.
2. Open the app: no update dialog should appear (this is the latest). Close and reopen
   it a few times: still no dialog and no repeated checks — copy the log and check
   `auto-check result=up-to-date` once, then `auto-check skipped reason=throttle`.
   The manual «بررسی به‌روزرسانی» button in Settings must still check immediately.
3. Open a chat field, tap the bubble, dictate a Persian sentence with a short pause,
   then go silent. The preview card's solid head must only grow, never shrink back or
   leap; text inserts by itself. Copy the log: `stableWords=` only rises,
   `queuedPeak=` stays small, `drainMs=`/`finishMs=`/`finalPassMs=`, `speechResumes=`
   is a small number, `insertMs=` stays low.
4. Dictate one long sentence (20+ s) with natural pauses; watch the stable head glide.
5. Telegram Saved Messages and Firefox address field, as in the 0.1.6 steps below;
   copy both logs. Branches 3 and 4 are not complete until these pass on device.

## TipVoice 0.1.6 — incremental final pass, stable live commit, focus grace (device)

1. Update to 0.1.6 (in-app update or the latest release APK); confirm version 0.1.6.
2. Open a chat field, tap the bubble, dictate a Persian sentence with a short
   mid-sentence pause, then go silent and do not tap again. The preview card head should
   turn solid progressively while only the last words stay muted; text inserts by itself
   after the silence. Copy the live log and check: `final source=live-finish`,
   `finishMs=`, `liveCharsBeforeFinish=` vs `finalChars=`, `stableWords=` rising during
   the sentence, `queuedPeak=`, `blipMs=`/`speechResumes=`, `insertMs=`.
3. Dictate one long sentence (20+ s) with natural pauses; watch the stable head grow
   instead of jumping, and check the log for the same `live-finish` line.
4. Telegram: open Saved Messages, tap the message field so Gboard and the bubble
   appear, tap the bubble once and say a Persian sentence with spoken punctuation
   (for example ending with «نقطه»), pause briefly mid-sentence, then go silent without
   tapping again. Check auto-insert, punctuation conversion, then copy the log
   (`package=org.telegram.messenger` or your Telegram variant, `inserted=true`).
5. Firefox: open Firefox without tapping any field — no bubble. Tap the address/search
   field: bubble appears and stays (no same-second flicker away). Dictate a short
   Persian search phrase, go silent, check insertion into the field. Switch to another
   app: bubble collects. Copy the log (`focus-grace hold` may appear; the bubble must
   not vanish while the keyboard and field stay).
6. Close the keyboard mid-recording once with speech (text finalises and inserts) and
   once without speech (nothing inserts); drag the bubble onto the ✕ and reopen the
   keyboard to confirm it returns.

## TipVoice 0.1.4 — hide bubble for this keyboard session (device)

1. Update to 0.1.4 (in-app update or the latest release APK).
2. Open a chat field so Gboard and the bubble appear. Hold and drag the bubble:
   a clear ✕ must appear at the bottom centre and highlight when the bubble is over it.
3. Drop the bubble on the ✕: it hides for this keyboard session only.
4. Close the keyboard and open it again: the bubble must return by itself.
5. Drag again and release outside the ✕: the bubble stays where dropped and the ✕ disappears.
6. Short tap still starts/stops dictation; while recording, dragging must not disturb it.
7. Copy the live log and check: `drag-start`, `hide-session`, `bubble-restored-next-keyboard`.

## TipVoice 0.1.3 — endpoint, warm-up, round bubble (device)

1. Update to 0.1.3 (in-app update or the latest release APK).
2. Open a chat field so Gboard and the round bubble appear; wait a second (model warm-up),
   tap the bubble once and speak a Persian sentence with a short mid-sentence pause, then
   go quiet. Do not tap again: text must auto-insert about 1.5 s after you stop speaking.
3. Check the bubble stays a round brand-blue disc while recording (amber ring/wave only)
   and the preview card is compact beside it and disappears right after insertion.
4. Repeat in Telegram (not yet device-tested).
5. Copy the live log and check: `warmUp pack=en-fa`, `firstLivePreviewMs=`,
   `trailingActualMs=` near 1500, `lastSpeechToStopMs=`, `blipsIgnored=`,
   `effects=noiseSuppressor`, `inserted=true`.

## TipVoice 0.1.2 — auto-insert after silence (device)

1. Install 0.1.2, grant overlay + microphone + accessibility, download the en-fa pack.
2. Open a chat field (this app, then Telegram) so Gboard shows and the bubble appears beside it.
3. Tap the bubble once, say one Persian sentence with a short pause in the middle, then go quiet.
   Do not tap again: after about 1.5 s of silence the text must insert itself into the field.
4. Repeat in Telegram. If insertion fails, a card must stay with «درج دوباره» and «کپی متن»;
   tap the field, then «درج دوباره».
5. Copy the live log from Settings and check: `target capture (record-start)`,
   `stop reason=auto-silence`, `inserted source=...`, `insertMs=` measured on its own.

# Manual Testing Guide (TipVoice v0.6)

Follow these steps to install and verify **TipVoice** ([github.com/PouryaFA81/TipVoice](https://github.com/PouryaFA81/TipVoice)) on an Android phone (Android 8.0 / API 26 or newer).

## Prerequisites
- An Android phone (Android 8.0+).
- One or more self-hosted OpenAI-compatible STT servers (e.g. **Speaches** running Whisper `large-v3-turbo` or `large-v3`) reachable over Tailscale, LAN, or public HTTPS.
- *(Optional)* A reachable OpenAI-compatible LLM server (e.g. **Ollama** with `/v1/chat/completions`) for AI cleanup testing.

---

## 1. Download & Install the Debug APK
1. Open the GitHub Actions run for this branch/PR and download the **`tipvoice-debug-apk`** artifact.
2. Unzip the archive to extract `app-debug.apk`.
3. Install on your phone:
   - Via ADB: `adb install -r app-debug.apk`
   - Or tap `app-debug.apk` on your phone and allow installation from unknown sources if prompted.

---

## 2. Complete First-Run Onboarding (Permissions)
Launch **TipVoice** and complete the four onboarding cards in order:

1. **Floating Bubble Overlay (`SYSTEM_ALERT_WINDOW`)** — tap **Grant Overlay** → allow display over other apps → return and verify **Granted**.
2. **Accessibility Text Insertion (`AccessibilityService`)**
   - **Android 13+ sideloaded apps:** Tap **Android 13+ blocked?** → **Open App Info** → **⋮** (top-right) → **Allow restricted settings** → confirm with PIN/biometrics.
   - Tap **Open Accessibility** → **Installed apps** → **TipVoice Text Insertion** → toggle ON → return and verify **Granted**.
3. **Microphone (& Notifications)** — tap **Grant Microphone** and allow both microphone and notifications.
4. **Battery Optimization Exemption** — tap **Exempt Battery** → **Allow**.
5. Tap **Continue to Settings**.

---

## 3. Configure & Test Each Connection Profile Type

Settings now opens on **Profiles** (above General and Privacy). Each profile is a card showing its name, language chips, model, cleanup on/off, an Active marker, and an on/off switch.

### A. Tailscale / Private Network (HTTP)
1. Under **Profiles**, tap **New** → choose **Tailscale / private (HTTP)**. The new profile card expands.
2. Enter your Tailscale host URL (e.g. `http://100.x.y.z:8010` or `http://<machine>.<tailnet>.ts.net:8010`).
3. Select **Bearer API key** (or **None**), enter your key (stored in `EncryptedSharedPreferences`), confirm the STT model, and tap **Save Profile**.
4. Tap **Test connection**.
   - **Expected:** Shows `HTTP 200 · <latency> ms — Connected` in green.

### B. Local Network (HTTP)
1. Tap **New** → choose **Local network (HTTP)**.
2. Enter your LAN server URL (e.g. `http://192.168.x.x:8010` or `http://homelab.local:8010`).
3. Set Auth (**Bearer API key** or **None**), confirm STT model, tap **Save Profile**, and tap **Test connection**.
   - **Expected:** Shows `HTTP 200 · <latency> ms — Connected`.

### C. Public Domain (HTTPS) + Auth Types + Opt-In User CA
1. Tap **New** → choose **Public domain (HTTPS)**.
2. **URL security rule check:** Type `http://stt.example.com` (plain HTTP on a public domain).
   - **Expected:** Inline error appears refusing plain HTTP (`HTTPS is required for 'stt.example.com'`), **Save Profile** is disabled, and **Test connection** refuses the request before touching the network.
3. Change the URL to `https://<your-public-domain>` and test your server's auth method:
   - **Bearer API key:** Enter API key → **Test connection** → verify `HTTP 200 · ... — Connected`.
   - **HTTP Basic:** Switch Authentication to **HTTP Basic**, enter username + password → **Test connection**.
   - **Custom header:** Switch Authentication to **Custom header**, enter header name (e.g. `X-API-Key`) and value → **Test connection**.
4. **Opt-in user CA check (optional):** If using a private CA certificate installed on Android, keep **Trust my own CA** OFF first and tap **Test connection** → verify a clear **TLS error** message appears. Toggle **Trust my own CA** ON, save, and tap **Test connection** again → verify it succeeds.
5. **Diagnostic error checks:**
   - Enter a wrong API key → **Test connection** shows `HTTP 401/403 · ... — Wrong API key or credentials`.
   - Enter a nonexistent model name → **Test connection** shows `HTTP 404/400 · ... — Wrong model name`.
   - Turn off Wi-Fi/Tailscale → **Test connection** shows `Unreachable host` / `Server unreachable`.
6. **Languages:** In the expanded profile, tap **Languages** and pick the language this profile is for (e.g. English only). Save. The card should show an English chip.
7. **Export without secrets:** Tap **Export**, paste into a text editor, and verify profile names/URLs/models/languages are exported with **zero** API keys, passwords, or header values.

---

## 4. Profile Switching, Enable/Disable, and Auto Language Routing
1. Add two profiles that share a server (for example **English** with language English and AI Cleanup on, and **Persian** with language فارسی and cleanup off). Both switches on.
   - **Expected:** A banner reads **Auto: English · فارسی**. The notification title is `TipVoice · Auto`. The Quick Settings tile subtitle includes `Auto`.
2. **On/off:** Turn Persian off.
   - **Expected:** The banner changes to **Locked to English**. Dictation sends `language=en`. The notification title includes `EN`. The English switch cannot be turned off while it is the only one on (toast: "Keep at least one profile on.").
3. Turn Persian back on. Tap the Persian card: it expands and becomes Active (the preferred endpoint if the two servers ever differ). English stays enabled, so auto-detect remains on. Switching does not turn the other profile off.
4. **Bubble long-press:** Turn **Floating Dictation Bubble** ON, then **long-press** (~0.5 s) the floating bubble without dragging.
   - **Expected:** **Select Server Profile** lists only enabled profiles, each with its language; tapping one makes it Active and updates the notification.
5. **Notification / tile:** With both enabled, use **Switch profile** or the TipVoice tile (while the bubble is running) to cycle the Active profile. Disabled profiles are skipped.
6. **Routing:** With both profiles on, dictate a short English sentence, then a short Persian one.
   - **Expected:** English uses the English profile (cleanup on, if configured). Persian uses the Persian profile (cleanup off). A mumbled or trailing clip should not produce a long repeat loop; if the first auto-detect looks wrong, TipVoice re-tries with each profile's language locked and keeps the cleaner result.

---

## 5. Silence Guard Verification
1. Focus a text field in Notes (with some existing text, e.g., *"Keep this"*).
2. Tap the floating bubble to start recording, stay **completely silent** for 2 seconds, and tap the bubble to stop.
   - **Expected:** Toast shows **`No speech detected`**, nothing is inserted (no hallucinated Whisper letters), existing text is untouched, and server logs show **no request** was sent.
3. Repeat with a very brief tap/noise (<0.3 s of speech).
   - **Expected:** Toast shows **`No speech detected`** and nothing is sent or inserted.

---

## 6. Dictation Tests (English, Persian, Cleanup, Dictionary & Snippets)
1. **English & Persian (`fa`):** Dictate into **Notes**, a **browser field**, and a **chat app** in both English and Persian (e.g. *"سلام، من می‌خواهم کتاب فارسی بخوانم."*).
   - **Expected:** Text inserts at cursor without losing existing text; Persian stays RTL with `ی`/`ک` and ZWNJ preserved.
2. **Custom Dictionary & Snippets:** Add a dictionary term and a snippet (e.g. `my email` → `user@example.test`) and confirm expansion works.
3. **AI Cleanup & 3 s Fallback:** Enable AI Cleanup with your LLM URL/model and confirm filler removal; then point LLM URL to an unreachable port (e.g. `http://127.0.0.1:59999`) and confirm raw STT text is inserted within 3 seconds without crashing.

---

## 7. Insertion Diagnostics, Telegram Placeholder & Nextcloud Notes (Issue #4)
1. **Telegram (English & Farsi):**
   - Open an empty chat input in Telegram (showing `"Message"` placeholder).
   - Dictate a Farsi sentence (e.g. *"سلام، تست"*).
   - **Expected:** Only the Farsi text is inserted — `"Message"` is **not** prepended.
2. **Nextcloud Notes (Verified `SET_TEXT` + `ACTION_PASTE` fallback):**
   - Open a note in Nextcloud Notes and dictate a sentence.
   - **Expected:** Even if `ACTION_SET_TEXT` returns `true` without updating the editor, TipVoice re-reads the field after ~150 ms, falls back to clipboard + `ACTION_PASTE`, and inserts the text (or shows a toast explaining what failed if both fail).
3. **Last Dictation Debug Panel:**
   - Return to TipVoice **Settings** and scroll to **Last Dictation (Debug)**.
   - **Expected:** Shows `rawServerText`, `textAfterCleanup`, `textInserted`, and focused-node metadata (`package`, `className`, `isEditable`, `text`, `hintText`, `isShowingHintText`, `textSelectionStart/End`, `ACTION_SET_TEXT result`, `textAfterSetText (150ms)`, `ACTION_PASTE result`).
   - Tap **Copy** to copy the debug block to the clipboard (e.g. for pasting onto PRs), and verify that force-closing/restarting the app clears the debug section completely (in-memory only).

## Bubble appearance (on a phone)

1. Settings > Bubble appearance. Drag Size and Opacity: the preview updates live, and the real bubble resizes and fades when you let go.
2. Turn on "Shrink to a dot when idle": after about 2.5 s the idle bubble becomes a small dot; touching it grows it back. Start a dictation: the bubble is fully opaque while recording.
3. With Calm motion / Remove animations on, the change should snap with no animation.

## Tap and hold (on a phone)

1. Default: tap the droplet to start, tap again to insert. Long-press opens the profile picker.
2. Settings > General > Hold to talk: press and hold the droplet to record, release to insert. A quick tap still toggles hands-free recording.

## Browser text boxes and keyboard-based bubble (on a phone)

The bubble now follows the soft keyboard, not "a focused editable field". Web boxes (Chrome, Samsung Internet, contenteditable editors) often never report themselves as editable, which is why the droplet used to stay hidden on some sites.

1. Settings > General > Show bubble only when the keyboard is open: this is on by default. Leave it on for this test. (Turn it off if you want the droplet to stay on screen even when the keyboard is hidden, except over password fields.)
2. Open **Chrome**, tap a page **search box** so the keyboard comes up: the droplet should appear. Dictate a short phrase: the text should appear in the box (or, if the page blocks accessibility insertion, a toast says **Copied. Paste it into the field.** and a long-press paste should work). Dismiss the keyboard: the droplet should hide.
3. Repeat in **Samsung Internet** on a search box.
4. Open a **contenteditable** editor in the browser (for example a site with a rich-text compose box, or a `data:text/html,<div contenteditable=true style="min-height:50vh">type here</div>` page) and repeat: keyboard up shows the droplet, dictation inserts or offers paste, keyboard down hides it.
5. Rotate the phone while the keyboard is up: the droplet should stay visible (it must not flicker away). Switch to the home screen or an app with no keyboard: the droplet should hide.
6. Size, opacity, shrink-to-dot and Hold to talk should still work while the droplet is shown.
7. **Sensitive fields:** in a native login screen, tap a password or OTP field: the droplet must stay hidden even though the keyboard is up. In a **web** password box this can fail, because Android often does not flag the field as a password; if the droplet appears, do not dictate into it, and file an issue with the site.
8. **Not a keyboard:** open the Galaxy Store (or Play Store) and start an update so a circling loading overlay appears, with the keyboard down. The droplet must stay hidden for the whole loading screen. The same goes for other system or progress dialogs that are not the soft keyboard.

## Batch 2 (not yet verified on a phone)

Everything below passed unit and Robolectric tests but has not been run on a device. Each item lists what to check.

### Sensitive fields (#3)
1. Needs the accessibility service on. Open a login screen in any app and tap the password field: the droplet should disappear while the field is focused and come back when you move to a normal field.
2. Same for a card number, CVV, PIN and one-time code field (banking and payment apps). If the droplet does not hide, note the app and field hint in an issue.
3. In a normal field with Settings > Privacy > Protect sensitive fields off, the droplet stays visible in password fields. Turn it back on afterwards.

### Session limit (#5)
1. Settings > General > Session limit: set it to 1:00 (the minimum) to test quickly.
2. Start a dictation and keep recording (speak or stay quiet with Auto-stop on silence turned off). At 0:45 a toast says about 0:15 is left; at 1:00 recording stops with a toast and the text recorded so far is still transcribed and inserted.
3. With the default 5:00, a 4:00 warning and a 5:00 stop. Dictate a long passage (3+ minutes) and confirm the server does not time out; if it does, the message says the server took too long to transcribe.

### Cleanup rules (#6)
Needs a profile with AI Cleanup on and a reachable LLM.
1. Settings > General > Cleanup rules: English is on, Persian is off by default.
2. English: say "Meet at five, actually six" (expect "Meet at six"), "Hello comma how are you question mark" (expect "Hello, how are you?"), and "First eggs, second milk" (expect a numbered list). Results depend on the model; note which model you used.
3. Persian dictation with Persian off inserts the raw transcript with no LLM call. Turn Persian on and check the model keeps the meaning.

### Writing style by app category (#7)
1. Settings > General > Writing style: four cards (Personal, Work, Email, Other). Tap one, pick a style, Cancel leaves it unchanged, Save applies it.
2. Set Email to Formal and Personal to Very casual. Dictate "hey are we still on for lunch tomorrow" in Gmail (expect capital and a final period) and in WhatsApp or Telegram (expect lowercase, no period). Style works without AI Cleanup (capitals and punctuation only) and also adjusts wording when it is on.
3. Dictate Persian in both: punctuation follows the style (no casing in Persian script).
4. Add an app: "+ Add app" > "Use last dictated app" after a dictation, and check the app now appears as a chip and takes that category's style. Remove it with the x.

### Local history (#11)
1. Settings > General > History is off. Dictate once: nothing is saved. Turn it on, dictate twice: both appear newest first with a total word count.
2. Copy puts the text on the clipboard, the bin removes one entry, Clear all empties the list. Force-stop and reopen: entries persist until cleared. Check nothing appears for dictations made while it was off.

### Quiet speech (#12)
1. Settings > General > Quiet speech: Input gain 100% and Speech sensitivity 50% match the old behaviour.
2. Speak softly from arm's length. With defaults TipVoice may report "No speech detected"; raise sensitivity to 80% and gain to 200% and retry. The bubble's wave should react more strongly.
3. Check that loud speech does not distort at 400% gain (clipping can lower accuracy); also test Auto-stop on silence still ends the recording after about 2 s of quiet.

### Export and import (#13)
1. Settings > General > Export and import. Export with the switch off, open the file in a viewer: it must contain words, snippets, profiles and settings but no keys or passwords.
2. Export with the switch on: the file contains keys, so keep it private. Import it on a second phone (or after clearing app data) and check dictionary, snippets, profiles, keys and settings return, and that Test connection works.
3. Try importing a random file (a photo or text file): a clear error appears and nothing changes.

### F-Droid readiness (#15)
No phone test needed. After the next release, check that the release APK still installs and starts (the build now omits the dependency-info block).

### Languages screen (#27)
1. Settings > General > Languages opens a multi-select list with search. Nothing changes until Save.
2. Choose only Persian and dictate Persian: the server gets the language hint. Choose English and Persian and dictate in each: the server auto-detects. Choose nothing: auto-detect.
3. Your earlier single language choice carries over after updating.

### Check and X buttons, and switching profiles in Hold to talk (#28, #29)
Both are off or hidden by default and have only been checked with unit tests.
1. Settings > General > Check and cancel buttons: turn on. In tap mode, tap the droplet to record: two round buttons appear beside it. The check stops and inserts; the X stops and discards without sending anything. They must stay on screen near the right edge and stop showing when recording ends.
2. With Hold to talk on, the buttons never appear.
3. With two or more profiles, the bubble notification has a "Switch profile" action; with Hold to talk on, tap it and a toast names the new profile. The Quick Settings tile also cycles profiles while the bubble runs.

### Repetition and stray-language filter
1. Settings > Filter bad transcripts is on by default. In Settings > General > Languages pick the languages you actually speak (fewer is better: one language is sent to the server as a hint, two or more means the server auto-detects).
2. Dictate a short clip in Persian, then in English, then mumble or trail off into silence at the end. The result should not contain endless repeats ("that that that ...", looping syllables) or words in an unrelated script.
3. Say "very very good" and "no no no": short repeats are kept.
4. Turn the switch off and repeat the mumble test: if the server loops, the raw loop now appears (compare in Last Dictation (Debug)).
5. Server side (not in the app): use a single language per profile when possible, a larger Whisper model, and a server that supports temperature fallback.

## On-device engine and language packs (v0.5, on a phone)

1. Fresh install (or clear app data): onboarding opens with **Your languages**. Pick one or more languages; the card names the packs and the download size. Tap **Download**: a progress bar shows MB done and total. Expected: one profile per pack appears in Settings, named after its languages, all switched on.
2. Settings → **Language packs**: every pack lists its download and installed size. Download one, tap **Cancel** halfway: the progress clears and nothing is left (the used-space line does not grow). Download again to the end: **Downloaded**. **Delete**: back to Download, used space drops.
3. Turn on airplane mode, dictate in a pack language with an on-device profile: text is inserted. Nothing is sent over the network.
4. Profile card → **Speech engine**: switch between On this phone and Own server. On this phone shows Language pack and Languages only (no URL, auth, model or Test connection). Own server shows the old fields, and the profile still works with your server.
5. On-device profile → **Languages**: only the pack's languages are offered. One language locks it; several let the pack decide.
6. Two enabled on-device profiles on different packs (for example English · Russian · Ukrainian and French · German): speak each language; the text comes from the matching pack and that profile's cleanup applies. Note the latency (both packs run).
7. One on-device and one server profile enabled: both run and the cleaner transcript wins.
8. Upgrade from v0.4 over the top (`adb install -r`): existing server profiles still dictate through the server, settings and accessibility stay as they were, and onboarding does not reappear.
9. Pick a profile whose pack is not downloaded and dictate: the bubble shows "Download the … language pack in TipVoice settings."

## Files tab: transcribe a recording (v0.6, on a phone)

You need a real recording of at least 10 minutes, such as a meeting or class from the phone's recorder app, plus a short Persian voice note.

1. Open TipVoice. Two tabs are at the bottom: **Dictation** (the old settings) and **Files**. Open **Files**, tap **Transcribe a recording**, and pick the meeting recording (m4a from Samsung Voice Recorder). In the dialog, the active profile is preselected. Choose **Auto** or one language, leave cleanup off, and tap **Start**.
2. The job screen shows "Reading the audio", then "Transcribing N of M", and a notification shows the same progress with **Cancel**. Press Home and open other apps: the notification keeps moving. When it finishes, the notification says "Transcript ready", and tapping it opens the transcript.
3. Check the text against the recording. Each paragraph has a timestamp that matches the audio (seek to two or three of them in the recorder app). Turn **Timestamps** off and on. Try **Edit**: change a word, go back, and open the job again; the edit is kept.
4. **Copy** and paste into a notes app. **Share** to a messaging app.
5. **Export**: TXT, Markdown, MD with inline times, and Word. Save each to Downloads with the system picker. Open the .docx in Scrollback's office viewer, Google Docs or Word. You should see a title, date and source line, timestamp headings, and paragraphs.
6. Persian: share the Persian voice note from the recorder app (**Share → TipVoice**) and lock the language to فارسی. In the result, the paragraphs read right to left. In the exported .docx, the paragraphs are right-aligned and right to left. In the .txt and .md, they show right to left in a text viewer.
7. Cancel and resume: start a long job, tap **Cancel** in the notification, and the job shows Cancelled with the pieces done so far. Tap **Resume**: it carries on from the next piece and does not read the audio again. Start another job and swipe TipVoice away from Recents, or reboot. The job then shows Interrupted, and **Resume** finishes it.
8. Own server: run the same recording with a server profile. Pieces are about 28 seconds or less, so each request stays well under the 25 MB API limit. Switch the server off halfway. The job stops with "Piece N of M: …" and Resume continues once the server is back.
9. Cleanup: with a profile that has a cleanup model, turn **Clean up the text** on for a short file. Each paragraph comes back cleaned. Without a cleanup model, the switch is greyed out.
10. Formats: try an mp3, an ogg/opus (from a messaging app), a 3gp/amr call recording and a short mp4 video. A file with no audio track fails with "This file has no audio track".
11. Rename and delete a job from its screen. Deleting removes the text and the stored audio, and the original recording is untouched.
12. Dictation still works as before: the bubble, accessibility and settings are unchanged.

## Bubble does not require a server (v0.6, on a phone)

1. Fresh install, or an upgrade from v0.4/v0.5 that only has an Own-server profile with no URL: open TipVoice → **Download a language**, pick a pack, wait until it is ready. You should now have an "On this phone" profile.
2. Open a text field so the droplet appears. Tap it (or hold, if Hold to talk is on) and speak. Expected: it starts recording and inserts text. It must not say "Configure a server profile".
3. If you tap the droplet with no pack and no usable server, a toast says to download a language pack, and the Language packs screen opens. It must not ask you to configure a server.
4. With an on-device profile and an Own-server profile both enabled, and the server one active: tap the droplet. It still starts without a server URL, and uses the pack on this phone.


## 0.1.5 device test (Armin)

1. Update from the in-app updater or the latest release APK; confirm version 0.1.5.
2. Open a text field (keyboard + bubble appear), tap the bubble once and speak immediately,
   quietly, with a short mid-sentence pause; go silent. Text should insert by itself about
   1.5 s after you finish. Copy the live log: check `ready=true`, `standby=true`,
   `firstSpeechAtMs`, `noiseFloorPeak` and `thresholdPeak` (threshold must stay <= 700).
3. Dictate one long sentence (20+ s) with natural pauses; watch the live card commit
   progressively; copy the log (`queued`, `final segments`, `decodeMs`, `trim`).
4. While recording with speech, close the keyboard: text should finalise and insert, bubble
   and card collect. Repeat closing with no speech: nothing inserts.
5. Open Firefox / a VPN app without tapping a text field: no bubble. Tap a text field:
   bubble appears. Switch apps: bubble collects.
6. Drag the bubble onto the ✕ (also while recording): hides for this keyboard session;
   close and reopen the keyboard: bubble returns.
7. Repeat the dictation in Telegram Saved Messages and send the log.
