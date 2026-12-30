# Changelog

## 0.1.38 (2026-12-30)

Automatic Persian/Azerbaijani detection with tinylid (Armin asked 2026-12-30
for Telegram/tinyasr's automatic language detection; manual switching stays,
Persian stays the default):

- New opt-in toggle «تشخیص خودکار زبان» in Settings, OFF by default. Turning
  it on downloads the tinylid model (~3.9 MB, SHA-256 pinned like the packs)
  into app-private storage. Detection runs on the phone, offline; no audio
  or text leaves the device.
- When ON and dictating on-device, tinylid judges the finished trimmed take
  restricted to exactly {fa, az} before the final decode. It reroutes only
  that dictation to the other language's pack when confident (p >= 0.65
  among the two) and the take has at least ~1.2 s of speech; short, mixed
  or uncertain takes, a missing pack, and server profiles all stay with the
  manual language. The manual setting/active profile never change, and
  Azerbaijani output is still Perso-Arabic script. The live preview stays
  in the manual language. Detected language/probability/decision are logged
  (metadata only) in the live log and diagnostic report.
- Engine re-vendored: tinyasr c2e03f2, library v10 (Apache-2.0 now). v10
  recognizes in exactly one language per session/file — no list, no
  guessing — so every decode now resolves one model code (tinylid among a
  multi-language profile's candidates when downloaded, else Persian, then
  Azerbaijani, then pack order). All 12 packs and the Silero VAD are
  byte-identical to the previous pin (same git blob ids at both commits),
  so no pack re-download and the Drive mirrors stay valid. The word-logp
  patch was re-applied and regenerated for v10.

Server mode stays optional/off by default; accessibility stays
insertion-only. Device verification is Armin's (see TESTING.md).

## 0.1.37 (2026-12-27)

Quiet-voice rescue (Armin's 0.1.36 device log, on-device Persian: noise
floor 25-36 and initialRms 12-13, but the VAD bar stayed at the fixed 350,
so his speech counted as silence — speechMs 70-90 over whole takes, take
peak 0.215, blank-on-speech decode, English "No speech detected" toast):

- Adaptive VAD bar: the first 600 ms of below-base audio measures the room
  (25th-percentile frame RMS); the bar becomes
  clamp(floor * 2.5, 60 scaled by sensitivity, base * 2) instead of
  max(350, floor * 2.5). Quiet room + quiet speech (RMS 70-200) now counts
  as speech and endpoints normally; steady hum still raises its own bar;
  pure silence/room tone still NoSpeech. Floor learning only from frames
  below the effective bar, so quiet speech never poisons it.
- SilenceGuard uses the same idea on the finished take (10th-percentile
  frame RMS) instead of the fixed 350, and reports peak/RMS/bar for logs.
- Capture: platform NoiseSuppressor no longer attached — on Armin's Xiaomi
  it crushed an already quiet voice while VOICE_RECOGNITION already carries
  the recognition front-end. Bounded software gain instead: slow-rise /
  instant-release adaptive gain (cap 3x) in the recorder before
  VAD/live/buffer, plus peak normalization of the trimmed take toward 0.7
  (cap 4x, soft-clipped) before the final decode. Silence is never
  amplified: normalization runs only after sustained speech was required.
- No-speech toast is Persian now and tells him what to do:
  «صدایی شنیده نشد؛ نزدیک‌تر یا بلندتر بگو و میکروفون را چک کن.»

Server mode stays optional/off by default, manual Persian/Azerbaijani
unchanged, 0.1.36 accessibility hardening untouched. Device verification
still Armin's (see TESTING.md).

## 0.1.36 (2026-12-27)

Accessibility/bubble hardening for Xiaomi (Armin's witness 2026-12-27:
the accessibility binding drops again and again on HyperOS — enabled in
settings but not connected — and then the bubble never appears on the
keyboard). Android forbids self-enabling accessibility, so this makes the
failure rare, visible and recoverable instead of silent:

- Health watchdog in the bubble service (30 s tick): enabled-but-not-
  connected beyond a 90 s grace posts ONE Persian notification whose tap
  opens accessibility settings; cleared on reconnect, re-notified at most
  every 6 h. Disabled-in-settings never notifies.
- Bubble fallback verified: while accessibility is disconnected the bubble
  stays visible (BubbleVisibility rule), so dictation is still reachable.
- Boot/update receiver (BOOT_COMPLETED, MY_PACKAGE_REPLACED, QUICKBOOT):
  restarts the bubble if it was on; when Android/MIUI refuses the FGS
  start, posts a tap-to-start notification instead. Swipe-away from
  recents (onTaskRemoved) likewise tries to restart / notify.
- Xiaomi keep-alive card in Settings (Persian/English): autostart deep
  link (MIUI security center, fallback app settings), battery
  no-restrictions, lock in recents.
- Persisted accessibility history (connect/disconnect totals, last
  health, broken-since) across process death, included in the diagnostic
  report; metadata only, no user text.

Manual Persian (default) / Azerbaijani switching and optional own-server
mode unchanged. Device verification still Armin's (see TESTING.md).

## 0.1.35 (2026-12-25)

Own-server mode kept and completed as a clean opt-in (Armin reversed a
same-day deletion order: «کاری کنیم این حالت سرور رو پیاده سازی کن حذف نکن
فقط اختیاریش قرار بده»). Audit found the server STT profile
(OpenAI-compatible `/v1/audio/transcriptions`), LLM cleanup
(`/v1/chat/completions`, raw-text fallback on error/timeout), command mode,
encrypted secrets excluded from export by default, and URL policy already
implemented, with on-device tinyasr Persian as the untouched default.
Three opt-in gaps fixed:

- A newly created own-server profile no longer hijacks dictation: it starts
  disabled with no URL and is not made active; a server profile without a
  URL can never be saved enabled. It only takes over after the user enters
  a URL and explicitly saves/enables it. Server fields stay hidden until
  the own-server engine is chosen.
- Server failure fallback: if the user's own server errors or times out,
  dictation retries once on the phone with the matching on-device pack
  (fa→en-fa, az→tr-az) instead of losing the take; with no pack downloaded
  the original server error is reported. Logged as `server-fallback`
  without user text.
- Command mode no longer forces an LLM call: text is sent to an LLM server
  only when AI cleanup is explicitly enabled for that profile; a selection
  alone never opts in. Cleanup UI now says so in Persian/English.

Manual Persian (default) / Azerbaijani in Perso-Arabic script unchanged;
no automatic mode, no Istanbul Turkish. No real server was configured or
contacted; real-server accuracy/speed remain Armin's device test.

## 0.1.34 (2026-12-23)

Perceived end-of-speech-to-insert delay from Armin's 0.1.33 phone log
(paste fixed ~230 ms, queuedPeak 4, VAD lines complete; but
speechEndToInsert 3124 / 3711 ms): the 2.7 s adaptive endpoint was the
delay. A confident-complete sentence (settled live text, nothing open or
a punctuated/mostly-settled tail, complete ending, no soft tail) whose
speculative whole-decode is running/done now ends at ~1.35 s of silence
at a 3 s setting (45%, floored 1.2 s, capped 1.5 s); the same sentence
without a speculative decode ends at 2/3; incomplete/thinking endings
(و/که/رو/را/اگه/کی…, trailing comma), open/unstable tails, soft tail and
low EOU still wait the full user setting. Speculative decode root cause
for dictation 2 (speechMs 1400, no speculative line, 714 ms serial
decode): the 3 s minimum speech — now 500 ms speech / 500 ms silence
(900 ms after an incomplete ending, so a likely-doomed decode does not
contend with live pushes; speculative thread also drops below live
priority, discard logs wastedMs, skip reasons are logged once per speech
end). A 500 ms snapshot is reusable via a silence-tail match gate (exact
prefix + only sub-soft-threshold padding added by the final trim), so
the earlier start still hits instead of missing on the 650 ms trim tail.
First preview: dictation 2's 2298 ms was 1290 ms waiting to speak +
1008 ms of speech (model bound ~0.9-1.0 s); speech-relative preview is
now logged in metrics and live lines, and pushes drain at 50 ms until
the first preview (host bench: first text at the same 1300 ms audio),
then the measured 100 ms optimum. Inserted text still whole-decode
FINAL_BEAM=5; exact Stitch design, manual Persian (default) / Azerbaijani
in Perso-Arabic script unchanged; no automatic mode, no Istanbul Turkish.

## 0.1.33 (2026-12-23)

Root-cause fixes from Armin's 0.1.32 phone log (224 chars inserted, stuck
none, but paste failed sel=-1..-1, speech-end-to-insert 4120 ms, first
preview 1832 ms, queuedPeak=7, adaptive cut 2.15 s vs 3 s set, VAD line
still truncated). Each fix measured/tested before release, not retweaked:
insertion decides from caret + advertised actions — no caret in an
effectively empty field skips paste entirely and SET_TEXT inserts first
(paste has nowhere to land without a selection; the 0.1.32 refresh/retry
could not create a caret), one paste attempt with no blind delays where
paste can land, decision logged with reason; final whole-decode segments
are serial again (parallel contended on tinyasr's own thread pool:
1002+1067+342 ms parallel vs ~463+494+593 ms serial) and the exact same
whole-decode (FINAL_BEAM=5, exact trimmed-audio match gate) now runs
speculatively during the trailing silence after 700 ms, discarded if
speech resumes, so decode overlaps the silence wait instead of stacking
after it; live pushes are fixed at the host-benchmarked 100 ms optimum
(50/100/200 ms pushes: total native 8485/6594/8565 ms, spike
881/396/1503 ms, first text at 1300/1300/1400 ms of audio — first preview
is bounded by ~0.9 s of speech the model needs, logged speech-relative),
no batch growth after slow pushes, pending preview audio capped at
200 ms so queuedPeak cannot exceed 4 chunks; adaptive endpoint honours
the user's setting — only confident-complete (high EOU, or commit/stable
text with final punctuation) ends early at 9/10 of the setting, medium/
weak/stable-alone wait in full; VAD diagnostics split into two lines so
thresholdPeak survives, log cap 512. Exact Stitch design, manual Persian
(default) / Azerbaijani in Perso-Arabic script unchanged; no automatic
mode, no Istanbul Turkish.

## 0.1.32 (2026-12-23)

Fixes from Armin's 0.1.31 diagnostic log (healthy, 240 chars inserted):
diagnostic report no longer shows a recovered step failure as
stuckPoint/error; paste insertion refreshes/re-focuses a fresh node,
restores caret selection, waits for the clipboard and retries once
before the verified SET_TEXT fallback (paste attempt logged); final
whole-decode segments decode two at a time (order preserved,
FINAL_BEAM=5 unchanged); live backpressure earlier (batch grows at
25/50 ms push cost, pending cap 0.375 s, early 50 ms cadence halved)
so the queue cannot build; adaptive endpoint nearer the user's
setting (complete 2/3, medium 5/6, weak full); live-log lines no
longer truncated at 200 chars (VAD softTailMs was cut). Exact Stitch
design, manual Persian/Azerbaijani unchanged.

## 0.1.31 (2026-12-23)

Fixes from Armin's 0.1.30 diagnostic log (healthy overall; latency and
robustness only, exact Stitch design unchanged): the live session is no
longer finished before the authoritative whole decode (833 ms saved on
that log; it is finished lazily only if the whole decode empties/fails,
inserted text still whole-decode FINAL_BEAM=5); live preview pushes at
50 ms cadence for the first ~2 s with earlier backpressure (batch grows
at 45/90 ms push cost, pending cap 0.5 s) for a faster first preview and
no queue build-up; adaptive endpoint floors scale with the user's
silence setting (complete sentence 1.5 s at a 3 s setting, weaker
signals nearer the setting, open tail needs a full stable second);
insertion prefers verified paste at a known caret (preserves existing
text/selection, separator included) with verified SET_TEXT fallback;
accessibility repair opens are debounced, try the fragment-args route
to TipVoice's own toggle, and the status screen waits out the bind
grace before showing the repair card; the diagnostic report no longer
prints dead server/LLM defaults for an on-device profile. Manual
Persian (default) / Azerbaijani in Perso-Arabic script unchanged; no
automatic mode, no Istanbul Turkish.

## 0.1.30 (2026-12-23)

Exact implementation of Armin's approved Google Stitch design
(28 frames: 7 screens, Persian/English, light/dark), UI layer only.
The app now opens on the Stitch five-tab shell — تنظیمات / دسترسی /
بسته‌ها / تشخیص / درباره (Settings / Access / Packs / Logs / About) —
with the Stitch design system throughout: `#F4F5F7` / `#16181D`
surfaces, `#004AC6` primary, `#2563EB` primary container, `#3B82F6`
halo, frosted-glass cards, glossy raised pill buttons and the single
TipsTopNetwork logo disc, Vazirmatn in both languages. Home carries
the exact Stitch cards wired to the real settings (floating bubble,
manual dictation language — Persian default, Azerbaijani in
Perso-Arabic script, no automatic mode, no Istanbul Turkish — silence
timeout slider, adaptive endpoint, auto-stop on silence,
sensitive-field protection); every pre-existing feature (profiles and
own-server/cleanup, files, history, dictionary, snippets, writing
styles, cleanup rules, backup, bubble appearance, packs) stays under
«امکانات بیشتر / More» and the sub-screens. Accessibility gets the
Stitch status screen with the real three-state segment
(connected / enabled-but-not-connected / disabled) and the matching
state card,
the repair steps and the «درستش کن» button straight to system
settings. Language packs show the featured Persian (en-fa) and
Azerbaijani (tr-az, Persian script) cards with real installed size,
download progress/cancel/retry/remove and real storage used; all other
packs remain under «بسته‌های دیگر / More packs». Diagnostics is the
Stitch «گزارش تشخیصی برای آنا» screen with the real masked,
text-free report (copy/share/save), real device/version/pack/access
state and the live log. About shows the real version and the real
update check (official download opens in the browser). The bubble is
the glossy Stitch disc with blue halo and white waveform; listening
shows the «در حال گوش دادن...» live-preview card (preview only),
processing/inserted/error show the Stitch status cards with real
values (no fabricated percentage), pending keeps «متن آماده است اما
درج نشد» with «دوباره درج کن» / «کپی متن», and long-press opens the
exact Stitch quick language switch with the profile list kept below.
Dictation engine untouched: whole-decode final text at FINAL_BEAM=5,
live preview only, pending guards and accessibility recovery exactly
as 0.1.29; no new permission. Device test is Armin's: install over
0.1.29 and judge every tab and bubble state against the approved
preview in Persian/English and light/dark.

## 0.1.29 (2026-12-21)

Accessibility recovery, from Armin's 0.1.28 device report (17:54): the
service was enabled in system settings but not connected
(`accessibilityEnabled=true accessibilityServiceConnected=false`,
`AccessibilityService instance is null`), so three whole-decode takes
failed to insert and sat pending with no target package, looping on
`blocked_package`. Nothing warned him before recording, and
onboarding/settings reported the permission as granted from the enabled
list alone. Android does not let an app enable or restart its own
accessibility service (MIUI drops the binding after process death/app
updates and does not always rebind), so this release detects and guides
instead of pretending: health is connected / enabled-but-not-connected /
disabled; tapping the bubble (or opening the app) in a non-connected
state shows a plain Persian repair card with a «درستش کن» button straight
to TipVoice's accessibility settings page (Android 14+ details screen,
general list otherwise) and the exact off/on step, and recording does
not start into a dead insertion path (a 1.5 s grace covers a bind
already in flight). When the service reconnects the card closes by
itself and pending text auto-retries under the existing guards (same
target package, editable, non-sensitive; unknown target stays on the
card with «درج دوباره»/«کپی متن» and a written reason instead of a
silent loop — pending policy now names `WAIT_ACCESSIBILITY`). The
service lifecycle is hardened and logged without user text
(created/connected with reconnect flag/unbind/destroy/interrupt, bind
counters in the diagnostic report), event/focus callbacks can no longer
crash the binding on a stale node, a cancelled scope is recreated on
rebind, and pinned target state clears on destroy. Onboarding/settings
now show granted only when actually connected. Dictation/whole-decode
0.1.28, manual Persian default + Azerbaijani manual (Perso-Arabic, no
auto, no Istanbul), design and permissions untouched; no new
permission. Device test is Armin's: simulate enabled-not-connected,
repair card, reconnect and pending auto-insert.

## 0.1.28 (2026-12-21)

Persian accuracy fix from Armin's 0.1.27 device samples: he dictated
«کشتم شپش شپش‌کش شش پا را» and got «کشتم شیپیشه شیپیش‌کش شش پا را», and
«شب یلداست باید برقصیم، با هم بریم برقصیم و بچرخیم و برقصیم و بچرخیم و باز هم برقصیم»
came back with «برقزیم» every time and «بار هم». The diagnostic report was
clean (no error/stuck point, cleanup off, dictionary empty) and every recent
take logged `final source=live-finish incremental-commits beam=4`: manual
mode still inserted the live incremental transcript (greedy mid-sentence
refreshes, beam-4 open tail), so early mis-hearings locked in as commits —
the same root 0.1.18 fixed for the old automatic mode, left behind in
manual mode. Now the inserted text always comes from the whole-recording
decode of the trimmed take at FINAL_BEAM=5; the live session is preview +
endpoint hint only, and its transcript is the last fallback only when the
whole decode is empty or fails (same pack, near-complete coverage,
non-blank), so words are never lost. The post-pipeline live-text override
(shorter-final / live-tail guard) is removed for the same reason. Log lines
now state the real source (`final source=whole-decode outcome=...` /
`final source=live-fallback reason=whole-empty|whole-error`, counts only,
no user text). Trade-off: the final pass pays one whole decode after the
endpoint silence (history: segment decodes ~300-500 ms, 0.1.5 finalPass
1115/1776 ms before the incremental shortcut) instead of reusing the
preview — accuracy over that wait. Manual Persian default + Azerbaijani
manual (Perso-Arabic script, no auto, no Istanbul), design, bubble,
insertion, diagnostic report and permissions untouched. Device test is
Armin's: the same two sentences must come back clean.

## 0.1.27 (2026-12-21)

«گزارش تشخیصی برای آنا» (diagnostic report for Ana), per Armin's all-projects
instruction. Settings gains a clearly labeled one-tap button that builds a
text-free diagnostic report, copies it and opens the share sheet with the
exact same payload; a second button saves the identical payload to a file
(`tipvoice-diagnostic-report.txt`) via the system document picker. The report
carries app version/code, tinyasr engine/pack, device + Android version,
active manual language/profile and installed packs, permissions with
accessibility enabled-in-settings vs service-actually-connected shown
separately (the 0.1.25 insertion lesson), bubble/keyboard state, masked
settings (server/LLM URLs reduced to scheme, secrets only as a present
count), self-test (pack ready, last warm-up, insertion service, last insert
path/char counts), last actions, stuck point and error lines with
timestamps, and the recent text-free log. Network is best-effort without new
permissions; exit IP/ping are n/a for offline dictation. Known secret values
and URL/bearer-like patterns are scrubbed from the whole report, unit-tested.
Dictation behavior, speed, design and language modes are untouched (manual
Persian default + Azerbaijani manual, no auto, no Istanbul). Device test is
Armin's.

## 0.1.26 (2026-12-21)

Play Protect audit (narrow reopening of frozen 0.1.25, no dictation/design/
language change). Audit of source and the released 0.1.25 APK: permissions
were already minimal (mic, overlay, foreground-service mic/dataSync/
mediaProcessing, notifications, internet; SMS/contacts/location/storage/
QUERY_ALL_PACKAGES explicitly removed), accessibility config is the minimum
the insertion path uses, release is not debuggable, icon/label are present,
targetSdk 35. The one dropper-like pattern was the in-app updater downloading
an APK and handing it to the system installer. That is removed: the update
check and announcement stay, and the button now opens the official release
download in the browser for a user-driven download/install; the FileProvider
that only served self-install is gone too. Trade-off: one extra browser step
and no in-app SHA-256 pre-check (installer signature check still applies).
Sideloading outside Play with an unknown developer certificate plus the
accessibility+overlay+mic combination can still trigger a Play Protect
warning; this removes the code-fixable part only and does not promise the
warning disappears. Device install test is Armin's.

## 0.1.25 (2026-12-20)

Armin's decision after the 0.1.24 device log: automatic Persian/Azerbaijani
is removed completely. Only two manual modes remain — Persian (default) and
Azerbaijani Turkish (Azerbaijan/Tabriz/Urmia, Perso-Arabic script, no
Istanbul route) — switched by hand in Settings or by long-pressing the
bubble. A stored "auto" setting migrates to manual Persian with the
Azerbaijani profile disabled. The dual-pack speculative decodes, segment /
whole-take language scoring, prior tracking and multi-profile auto-routing
are deleted from the dictation path, and file transcription has no Auto
choice (Persian is its default), so mixing by language guess is impossible
and Persian no longer pays the dual-decode cost. Unit tests cover the
auto-to-Persian migration, manual fa-only / az-only single-pack decodes,
exactly-one-enabled switching, manual active-profile routing and the file
default. No new sensitive permission. Real speed/accuracy only proven by
Armin's device test.

## 0.1.24 (2026-12-20)

From Armin's 0.1.23 device log 2026-12-20 20:24 Tehran, AUTO mode,
prior=az: Persian «کی میای تقریباً» inserted «کئینییک تخریبن.» twice
(fa 15 chars/9 tokens/3 words, scores -1.631 and -0.773; az 18/12/2,
scores 0.195 and 0.599). Root: linguistic signs only REWARDED known
words — a nonsense decode paid nothing for unknown words, so biased raw
cross-pack logp + short-take prior + margin rescue buried a clean
three-word Persian decode. Fix is architectural, not a calibration
nudge: every decode now gets a lexical-plausibility term (known-word /
own-language morphology ratio rewarded, unknown-token ratio penalised,
full weight on short takes, reduced on long takes where names and
loanwords are legitimate; Azerbaijani words inside an fa decode count
unknown for fa and vice versa), and the prior margin rescue no longer
applies when the winner is decisively more plausible than the prior
side. Everyday short Persian vocabulary (میای/تقریباً/…) added; log line
gains numeric `lex=` per side, still no user text. All prior witnesses
stay unit tests: pure short Azerbaijani, «آنا حالین نئجه‌دی نه خبر»,
the 17 s Azerbaijani take, clear Persian, mixed take, plus both 20:24
takes and their mirror. No Istanbul route, Azerbaijani stays
Azerbaijan/Tabriz/Urmia in Perso-Arabic script, no new sensitive
permission. Honest limit unchanged: no pure-az tinyasr pack, and
short/mixed/loanword takes stay inherently ambiguous for the model;
real accuracy only proven by Armin's device test.

## 0.1.23 (2026-12-20)

From Armin's 0.1.22 device log 2026-12-20 19:59 Tehran: «بدجور قاطی کرد»
— fa/az kept mixing. Root chain found in code, not calibration guesswork:
(1) segment 1 az blank killed the whole segment path (0.1.20 rule: any
blank segment -> whole-take), so the 17 s Azerbaijani take was decided as
one block; (2) the blank segment poisoned the merged az logpSum to null,
the scorer substituted fake defaults (meanLp=-1.2, lpPerSec=-6) and fa won
-0.162 vs -1.440 although the real az segment scores sum to meanLp=-0.528;
(3) raw cross-pack logp is biased — en-fa spells Azerbaijani speech
Persian-style confidently (fa meanLp=-0.382 on that take), so uncalibrated
comparison systematically flips Azerbaijani to fa; (4) the fa win flipped
the prior, cascading into the next takes.

Architecture redesign of the language decision:
- A blank segment side is decisive evidence for the other language in
  that segment, never doubt about the segment path; both-blank segments
  (silence) are skipped; smoothing never flips onto a blank side.
- Merging never poisons logp: a blank segment contributes zero; only a
  segment with tokens but no score voids the merged score. A side without
  native score gets neutral equal logp terms, never crushing defaults.
- Cross-pack calibration: az meanLp offset +0.05 before comparison,
  logp-per-second down-weighted (0.22 -> 0.18; it double-counted meanLp
  and punished the az pack's higher token rate).
- A narrow whole-take win inserts its text but does not flip the prior
  (margin < 0.6 keeps the prior), ending the cascade.
- Segment rejection now logs its numeric reason (`auto-seg rejected
  reason=...`) and each segment logs faScore/azScore; silent fallback hid
  this root for a full version.
- Persian-only, Azerbaijani-only, short takes, switching, pending and
  speed paths unchanged; no Istanbul route, no new sensitive permission.
  Honest limit: no pure-az tinyasr pack exists (tr-az file remains,
  decode restricted to az only) and short/mixed/loanword takes stay
  inherently ambiguous for the model; real accuracy only proven by
  Armin's device test.

## 0.1.22 (2026-12-20)

From Armin's 0.1.21 device log 2026-12-20 01:00 Tehran: the Persian take
inserted cleanly but az stayed empty through every 0.1.21 retry
(pad/gain-pad/greedy-pad all chars=0), one-pack-failed winner=fa, and the
retries cost finalPass 2306 ms / speechEndToInsert 4115 ms. The Azerbaijani
take won (az 0.792 vs fa -0.606, speculative hit, ~2.3 s) but inserted
«یاغچی، کیبوردون تزه. نوسخسیندن تئز‌تئز ائلییرم» for «یاخچی، کیبوردون
تازه نسخه‌سیندن تست ائلییرم».

- Empty-decode root cause, host-verified with the real packs: the RNN-T
  decoder emits blank on every frame when the forced language mismatches
  the speech (en-fa restricted to fa on English JFK: words=0; az on Persian
  speech: chars=0). Not the Silero VAD gate (the piece decodes, segmentMs
  300-500, still blank), not trim/gain/beam (all retry variants empty on
  host and device). The ineffective retries are removed; an empty
  restricted decode is the mismatch signal auto scoring needs, logged
  numerically (`empty-decode pack=... codes=... peak=...
  reason=blank-on-speech|silence`). Auto mode keeps its one meaningful
  second chance: an empty speculative side whole-decodes once on the
  trimmed audio after the endpoint. Persian finalPass should drop back.
- Witnessed Azerbaijani spelling (Tabriz/Urmia, Perso-Arabic script only,
  Persian untouched): یاغچی->یاخچی, تزه نوسخسیندن->تازه نسخه‌سیندن
  (تزه alone stays), تئز‌تئز ائلییرم->تست ائلییرم. No Istanbul forms.
- Short takes, fa/az switching, segments and pending unchanged; no new
  sensitive permission. Real accuracy/speed only proven by device test.

## 0.1.21 (2026-12-19)

Regional Tabriz/Urmia Azerbaijani focus (Armin's mother will use it; his
order: Azerbaijani of Azerbaijan/Tabriz/Urmia and the Turkic towns around
Urmia — NOT Istanbul Turkish, NOT Baku standard alone). Witness 0.1.20
2026-12-19 23:39 Tehran: «آنا نئجه‌سن؟ نظرین کیبورد قشنگ ایشلییر» inserted
as «آنا، نئجه‌سن؟ نزریین کیبور قشه ایشلییر»; two takes were
one-pack-failed with empty az (chars=0) and fa won by default.

- Pack check, transparent limit: tinyasr has NO pure-az pack (checked the
  pinned commit and upstream main: only tr-az.tzf.gz). The tr-az file
  therefore stays and its internal Istanbul model is NOT removed — but no
  route, label, picker or vocabulary in the app offers/selects Istanbul
  Turkish any more: `tr` left the app language list and name normalisation,
  the pack is labelled just "Azerbaijani", file transcription never offers
  tr, and every decode stays restricted to `az` (never widened to tr).
- Empty whole decode root cause: the native file pass gates on Silero VAD
  frames and a language-restricted decode can return chars=0 on real
  speech (host-verified: en-fa restricted to fa returns empty on English
  speech in every variant). An empty decode of energetic audio now retries
  the SAME restricted language with 800 ms silence padding, then
  peak-normalised gain + padding, then greedy + padding, each logged
  numerically (`empty-retry pack=... variant=... chars=...`).
- one-pack-failed is no language evidence: the survivor's text still
  inserts, but the prior language stays the detected/prior language
  (logged `failed=... prior=...`) instead of silently flipping to fa.
- Regional spelling/lexicon: نظرین/کیبورد/قشنگ witnessed fixes, exact
  greeting garbles («هالته تؤرجه خبر», «آناهالین ایجادینا خبر») and family
  everyday Tabriz/Urmia vocabulary (ننه/آنام/ائوده‌دی/زحمت اولماسا/بویورون…),
  Azerbaijani output only; Persian text untouched. Istanbul forms
  (nasıl/nerede/istiyorum/anne/evet/lütfen…) are deliberately absent.
- Short-take, fa/az switching, segments, pending insert and speed paths
  unchanged; no new permissions. Real accuracy only proven by Armin's
  device log.

## 0.1.20 (2026-12-19)

Short Azerbaijani takes in automatic mode. Armin's 0.1.19 device witness
(2026-12-19 20:47 Tehran): three short Azerbaijani takes (~2.1-2.2 s speech,
prior=az) came out garbled («آنا، هالته تؤرجه خبر» / «آناهالین ایجادینا خبر»)
and he typed by hand, while longer takes the same evening were clean. The
first attempt's speculative az decode was empty (chars=0, tokens=0) and the
old last-resort fallback scored and inserted the garbled live-final
(priorSource=live-final, fa -0.886 vs az -1.105); attempts 2/3 picked az
(0.115 vs -0.648, -0.221 vs -0.982) but the short-take text was still mangled.

- The live-final NEVER enters automatic scoring or insertion now. A
  speculative side counts only with real text; an empty/failed side
  whole-decodes again on the trimmed audio (source=whole-retry), a blank
  whole decode is a failed side (never a fake score), and an empty side in
  any checkpoint segment falls through to the whole-take choice so that pack
  retries whole. Both sources are logged (faSource/azSource/winnerSource).
- Short-take calibration (<=3 s speech): stronger prior bonus and a wider
  flip margin, Azerbaijani greeting vocabulary counts (halın/necədir/
  hardasan/xəbər/danışıram), Azerbaijani words in Perso-Arabic script
  (حالین/نئجه/هارداسان) count for az and against an fa attempt, nonsense
  letters (تؤرجه class) and fragmented single-letter tokens are penalised.
  Unit tests replay all three witness attempts (az wins each) and a clear
  short Persian sentence after an Azerbaijani prior still flips to fa.
- Azerbaijani spelling: halın -> حالین (not هالین), necədir -> نئجه‌دی,
  the witnessed «کی، بوردان» split rejoins to «کیبوردنان» and joined
  «آناهالین» splits to «آنا حالین» — Azerbaijani output only, never the
  Persian script-purity pass.
- Speed, pending insert, segment choice and the adaptive endpoint are
  unchanged; no new permissions. Real accuracy is only proven by Armin's
  device log.

## 0.1.19 (2026-12-19)

Segment-level automatic fa/az choice. Armin's 0.1.18 device witness
(2026-12-19 20:20 Tehran) was a mixed take — a Persian sentence, then an
Azerbaijani one («سن حالین نئجه‌دی، هارداسان؟»). Both packs whole-decoded
speculatively (postEndpointDecodeMs=0, finalPass 160 ms, speech-end-to-insert
2160 ms), but whole-take scoring picked fa (73 chars/16 words, score -0.351)
over az (28 chars/4 words, -0.537 — the az decode only covered the
Azerbaijani tail), and the Azerbaijani part was inserted Persian-mangled
(«سن هال ن جده هارداسان»). One language per take is not enough.

- Checkpoint segments are now sentence-sized: a pause checkpoint fires after
  ~1.2 s of speech (350 ms pause, silence checkpoint at 450 ms), so each
  sentence is whole-decoded by both packs speculatively during the take.
  Each segment is scored on its own (whole-vs-whole, conservative margin),
  finished with only its winner language's corrections, and the winners are
  joined in order — boundary word overlap de-duplicated, a sentence stop
  added only on a language switch without terminal punctuation, no invented
  punctuation inside one language. A short/uncertain segment (<=3 winner
  words or <1.5 s, margin <0.6) follows its neighbours instead of flipping
  the language on its own; a clear margin always wins, which is what lets a
  genuine fa->az or az->fa switch through. Per-segment numeric log
  (winner/margin/words per side/smoothed), never user text.
- Anything doubtful (fewer than two segments, a failed pack in a segment,
  coverage gaps) falls back to the 0.1.18 whole-take choice exactly.
  Pure Persian, pure Azerbaijani, greeting fixes, pending insert, long-take
  manual stop and the adaptive endpoint are unchanged; real accuracy is only
  proven by Armin's device log.

## 0.1.18 (2026-12-19)

Automatic-mode text quality back to whole-decode level, without giving back
the speed. Armin's 0.1.17 device log (2026-12-19 19:01 Tehran) was fast —
speculative hit, postEndpointDecodeMs=0, finalPass 215/89 ms,
speech-end-to-insert 2.34/2.02 s — but he immediately reported the automatic
text full of spelling errors and Persian/Turkish letters constantly mixed.
Root cause: 0.1.16/17 scored and inserted the prior language from the
incremental live-final (beam 4, greedy mid-sentence refreshes), while the
other side was a beam-5 whole decode — different quality, different score
kind, and the winner text was the rough live text.

- Both packs now whole-decode speculatively during the trailing silence /
  periodic checkpoints (other pack first, then prior; separate engine, both
  packs resident, never queued behind the live session). Witness decodes
  were 353-522 ms each, so the pair fits inside the 1.5-1.9 s endpoint
  silence wait starting at the 600 ms checkpoint. Scoring is whole-vs-whole
  logp with the conservative margin (near-tie keeps the prior; margin logged
  numerically). The live-final is only a last-resort fallback when a whole
  decode fails; a missing speculative attempt whole-decodes that side after
  the endpoint. Log: winnerSource (whole-speculative/whole-post/live-final),
  prior/other speculative decode times, postEndpointDecodeMs,
  speechEndToInsertEstMs — numbers only, never user text.
- Script purity: the automatic winner is inserted single-script. Azerbaijani
  winner goes through Perso-Arabic conversion only (Persian rules never run
  on it) and even technical Latin tokens are transliterated; Persian winner
  gets full Persian corrections and any leaked Latin token is transliterated
  without Azerbaijani lexicon fixes touching the Persian text. The scorer
  also penalises mixed script per token (Latin/Azerbaijani letters in the fa
  attempt, Arabic-script/Persian-only letters in the az attempt), so a
  letter-mixed decode loses to a clean one.
- Endpoint: trailing silence still ran 1.88-1.98 s on device because the
  stable-text branch required partialWords<=1 while the witness tail stayed
  partialWords=3 (stable=3), so the stop waited for the native commit.
  Stable text (unchanged 500 ms) with a settled head covering at least half
  the words now takes the complete-sentence floor (1.5 s automatic);
  thinking pauses ending in «و»/«که»/ki are still protected, and turning
  adaptive pause off restores the fixed maximum exactly.
- No new permissions; bubble/update, pack downloader, pending insert and
  Play Protect fixes untouched. Real accuracy/latency only proven by
  Armin's device log.

## 0.1.17 (2026-12-19)

Pending insert that actually retries, and fast manual stop on long automatic
takes. From Armin's 0.1.15 device log (2026-12-19 14:26 Tehran; 0.1.16 was not
installed yet, update check hit UnknownHost): a 16 s automatic take stopped by
manual tap took finalPass ~5 s (both packs whole-decoded after the tap), the
keyboard closed during processing, focus moved to com.miui.home, every insert
round failed, the 147-char text went to clipboard + pending card — and when he
returned to Google Messages nothing retried automatically. Manual Persian
takes after that inserted fine.

- Pending insert is a real state machine now: the text stays on the card until
  a successful insert or the user's explicit dismiss (a new dictation no
  longer silently drops it, and a second failed insert appends). It
  auto-retries when focus/keyboard returns to the SAME package the dictation
  started in, bounded by a 5-minute window, 10 attempts and an 800 ms minimum
  interval, with numeric logging (decision/attempts/chars, never text).
  Launcher/system-UI/own windows and sensitive fields never receive it —
  insertion candidates from those packages are excluded outright — and a
  different app needs the card's manual «درج دوباره» tap as confirmation.
- Periodic speculative checkpoints: during a long automatic take the
  non-prior pack decodes in segments at stable pauses (>=5 s speech + 350 ms
  pause) or forced at 9 s of continuous speech, on a separate engine thread
  so the live session is never queued behind it. Manual tap and silence
  endpoint now share the fast path: only the tail since the last checkpoint
  (400 ms overlap, boundary words de-duplicated) decodes after the stop, the
  segments merge, and the prior language still comes from the live-final.
  Segments cover past audio, so speech resuming invalidates only the
  "that was the end" assumption, not the segment. Any gap/failure falls back
  to the whole decode. Log: speculative hit/miss, stopReason, segments,
  tailDecodeMs, savedMs, postEndpointDecodeMs.
- Auto-language scoring: relative coverage — a decode covering under 60% of
  the other's words (witness: az 7 vs fa 30 words on 16 s, prior=az) pays up
  to -1.2 scaled by the shortfall, so a short confident fragment cannot beat
  a full decode; comparable lengths are untouched (pure-Azerbaijani and mixed
  witnesses unchanged). Above the plausible speaking rate the coverage
  penalty is now quadratic, so a long hallucinated decode cannot win on
  length alone. relCov added to the numeric auto-lang log.
- No new permissions; bubble/update, pack downloader and Play Protect fixes
  untouched. Real latency/accuracy only proven by Armin's device log.

## 0.1.16 (2026-12-19)

Faster automatic fa/az insertion. Armin's 0.1.15 device logs proved the mechanism
and exposed the cost: adaptive endpoint stopped after ~1.9 s of silence, then both
packs re-decoded sequentially (616+612 ms mixed sentence, 400+411 ms pure
Azerbaijani), so speech-end to insert stayed ~3.2-3.5 s. The pure Azerbaijani
sentence «نه وار، نه یوخ، نئجه‌سن، هارداسان؟» inserted perfectly (az 1.073 vs
fa -2.350); the mixed one's Azerbaijani head came out garbled.

- Speculative decode: in automatic mode the non-prior pack now decodes the
  buffered audio during the trailing silence (checkpoint at 600 ms of silence),
  and the prior language is scored from the live-final — the live session already
  decoded the take incrementally and its words carry native logp, so no second
  whole decode of the prior pack happens after the endpoint. Choice justified by
  host smoke with the real packs (jfk.wav, both packs): live-final mean logp per
  token -0.346 vs whole-decode -0.367 (en-fa) and -0.144 vs -0.096 (tr-az), same
  word counts — the scorer compares like with like. Speech resuming after the snapshot invalidates the
  speculative result (generation gate); recording continues and a fresh checkpoint
  may run. Anything doubtful (live coverage/logp missing, speculative absent or
  invalidated) falls back to the 0.1.15 whole decode for that side. Numeric log:
  speculative hit/miss, savedMs, prior/other source, postEndpointDecodeMs and an
  estimated speech-end-to-insert total; never user text.
- Endpoint: a native sentence commit now takes the complete floor even without
  final punctuation, and stable live text (unchanged >=700 ms, settled head,
  nothing much open, no conjunction ending) ends a complete sentence at the
  1.5 s automatic floor instead of waiting for the ~1.6 s native commit plus the
  old 2.1 s medium floor (the witnessed 1.97 s). Thinking pauses ending in
  «و/که»/ki still wait for the user's maximum; disabling adaptive endpointing
  restores the old behaviour exactly.
- Azerbaijani greeting lexicon: witnessed mishearings repaired conservatively in
  greeting context only («ناوار نایخ» -> «نه وار، نه یوخ», «نجاسا/نجسن» ->
  «نئجه‌سن» after the greeting or before «هارداسان»); the garbled tail is not
  guessed at, and Persian dictation never passes through these fixes.
- No new permissions; bubble/insert/update, pack downloader and Play Protect
  fixes untouched. Real latency/accuracy only proven by Armin's device log.

## 0.1.15 (2026-12-19)

Automatic Persian/Azerbaijani dictation and a shorter, adaptive pause. Armin
asked for both after the 0.1.14 log showed dictation waiting the full 3.0 s
silence (~3.3 s perceived) and a Turkish sentence typed with the Persian model.

- Three dictation-language modes: Persian, Azerbaijani Turkish (Perso-Arabic
  script), and automatic Persian/Turkish. Automatic needs both packs (en-fa +
  tr-az); a missing pack is announced transparently instead of silently
  guessing. Live text is provisional in the prior (last manual/detected)
  language; at the end the buffered audio is re-decoded sequentially with both
  packs, each restricted to its language — never two live sessions, never the
  live-final text inserted. The winner is picked by combined scoring
  (normalised native logp, speech coverage, transcript damage, linguistic
  signs, weak prior, conservative margin) and only the winner's cleanup runs:
  Azerbaijani output stays Perso-Arabic, Persian cleanup never touches it.
  Numeric calibration logging only, never user text. Manual switch and bubble
  long-press remain. Accuracy for short/mixed/Urmia-dialect sentences is only
  proven by Armin's device test.
- Native: vendored tinyasr gains a documented, reapplicable patch
  (native/tinyasr-tipvoice.patch) exporting each word's summed token
  log-probability and token count to Kotlin.
- Adaptive endpoint: tinyasr's end-of-utterance signal (previously ignored)
  may end a complete, stable sentence after ~1.2 s of silence (~1.5 s in
  automatic mode), ~1.8 s at medium confidence. Host smoke with the real
  packs proved neither en-fa nor tr-az carries tinyasr's EOU head, so the
  policy also accepts the equivalent native sentence commit (stable text,
  nothing open; final punctuation takes the fast floor). Incomplete endings, soft
  tails, unstable partials and short speech still wait up to the user's
  maximum. Returning speech invalidates the hint. The setting is now
  «حداکثر مهلت سکوت» (maximum silence wait, default 3.0 s) with a switch to
  disable adaptive endpointing and restore the old behaviour exactly.
- No new permissions; Play Protect fixes (0.1.12), bubble/insert/update and
  the 0.1.14 pack downloader are untouched.

## 0.1.14 (2026-12-18)

Pack downloads were very slow on Armin's Iranian internet. Root cause: every
pack (tr-az, en-fa, VAD) downloaded only from raw.githubusercontent.com
(dkaraush/tinyasr, pinned commit) — neither GitHub Releases nor Google Drive.

- The exact same pinned tr-az, en-fa and silero_vad files (identical size and
  SHA-256, verified on upload and on read-back) are now mirrored on Armin's
  Google Drive. The downloader tries Drive first and falls back to GitHub.
- Resumable downloads: a partial file is kept and the next attempt continues
  with a Range request, on whichever source serves it. Cancel keeps the
  partial and shows «ادامه دانلود» (Paused) instead of starting over.
- A failed, stalled or very slow source (< ~48 KiB/s sustained) is abandoned
  automatically and the download resumes on the next source; whole rounds
  retry with backoff. A corrupt copy is deleted and fetched once more from
  the other source.
- The pinned SHA-256 check is unchanged and mandatory: only a complete,
  matching file is unpacked; a partial is never activated.
- Progress UI (Settings Azerbaijani card, language-pack list) shows percent,
  active source (Google Drive / GitHub) and live speed.
- No new permissions; Azerbaijani Perso-Arabic script, bubble, insert, 3.0 s
  silence and the 0.1.12 Play Protect fixes are untouched. Real speed on
  Armin's Iranian connection is only proven by his device test.

## 0.1.13 (2026-12-18)

Azerbaijani Turkish dictation in Perso-Arabic script. Armin (Urmia Azerbaijani
Turk) asked for Azerbaijani so dictation does not mistype it, and was explicit:
«با فارسی، چون ما لاتین نمی‌نویسیم» — the text must be in Persian script.

- The official tinyasr tr-az pack (Turkish + Azerbaijani, ~31 MB download,
  GPL-3.0-or-later, pinned commit + SHA-256) is an optional in-app download
  with progress/cancel/verify, exactly like en-fa; the APK does not grow and
  Persian users download nothing extra.
- One-tap dictation-language switch in Settings and on the bubble card
  (long-press): فارسی (default) / ترکی آذربایجانی (خط فارسی). Dedicated
  on-device profiles with stable ids; only the chosen one of the pair stays
  enabled so dictation locks to one model; switching mid-recording is refused.
- New AzerbaijaniText layer converts the pack's Latin output to the
  Perso-Arabic script Iranian Azerbaijani is written in (ə/ğ/ı/ö/ü/ç/ş/x/q,
  vowel positions, ZWNJ copula/future suffixes, Persian digits and
  punctuation, a lexicon of frequent Urmia words and Persian loanwords).
  Live preview, final insertion and file transcription all pass through it;
  no Latin reaches the user except genuine technical tokens. Persian cleanup
  rules never run on Azerbaijani text and vice versa.
- File transcription offers the same language choice; the dedicated
  Persian/Azerbaijani profiles stay selectable there even when the other
  language is active for dictation.
- Honest limit: the pack is standard Azerbaijani; the Urmia dialect and
  Persian loanwords may sometimes err. Accuracy is only proven by Armin's
  own voice test — no guarantee is claimed.
- No new permissions; bubble, insert, 3.0 s silence, temporary hide, update
  check and the 0.1.12 Play Protect fixes are untouched.

## 0.1.12 (2026-12-18)

Play Protect blocked installation on a second phone («this app can request
access to sensitive data») with no install-anyway option. Root-cause audit of
the manifest and inherited libraries:

- Removed REQUEST_INSTALL_PACKAGES (in-app update still downloads, verifies
  SHA-256 and hands the APK to the system installer; Android now asks the
  user to allow installs from TipVoice on first update instead of the app
  holding the permission) and REQUEST_IGNORE_BATTERY_OPTIMIZATIONS (the
  onboarding button now opens the system battery-optimization list).
- Sensitive permissions (SMS, contacts, call log, phone, location, broad
  storage, QUERY_ALL_PACKAGES, notification listener) are explicitly
  stripped with tools:node="remove" so no library can merge them in. What
  remains is the minimum: internet (update + model pack), microphone,
  overlay bubble, foreground-service microphone/data-sync/media-processing,
  notifications.
- The accessibility service now declares isAccessibilityTool with a clear
  FA/EN summary and description: it only inserts dictated text into the
  focused field, reads only the current selection for voice commands, never
  reads/stores/sends other screen content, and stays hidden in sensitive
  fields. canRetrieveWindowContent stays because insertion must find the
  focused editable node and verify the insert; event types stay limited to
  focus/click/selection/window changes.
- Launcher/adaptive icon verified as the single TipsTopNetwork double peak
  in every density (the generic Android icon in the Play Protect dialog is
  Google's placeholder for an unknown app, not the app icon).
- Honest limit: Play Protect is Google-side. Removing sensitive permissions
  and declaring the accessibility tool properly raises the chance of passing,
  but only installation on the target phone proves it.

## 0.1.11 (2026-12-18)

Branch 7 starts with offline audio-file transcription (Armin asked for the
recommendation; server mode stays a later, separate decision). Branches 3 and 4
closed on the 0.1.10 device log: a 26 s sentence with pauses did not cut, the
3.0 s endpoint and monotonic stable head held, insert was clean, and Telegram
and Firefox passed.

- Files tab is now explicitly on-phone only: only enabled on-device profiles
  are offered (Persian fa preselected from the en-fa pack), the picker takes
  audio only via SAF with no broad storage access, and cleanup/server paths
  are not offered in this branch. Nothing is uploaded.
- Formats m4a, mp3, ogg, opus, wav, aac and flac decode through
  MediaExtractor/MediaCodec (plain WAV directly) to 16 kHz mono, split at
  pauses into at most 30 s pieces, and transcribe offline with the same
  tinyasr engine; live segment text, real decode/transcribe progress, safe
  cancel/resume, and editable output with copy, share and txt/Markdown/Word
  export stay wired. Long files stream through a PCM file in chunks instead
  of one giant in-memory WAV.
- Clear Persian errors for empty, too-short, corrupt and unsupported files;
  raw codec text and file paths never reach the UI. File diagnostics log only
  format, duration, segment/char counts and timings — never the file name,
  path or transcript text.
- Local/virtual tests before release: generated samples in every format
  decoded to 16 kHz mono at the right duration, empty/corrupt rejected,
  short/silence/cancel/long-file (3 min, segmented) unit tests, plus the full
  unit suite and native smoke in CI. Android MediaCodec itself and a real
  voice note still need Armin's device test.

## 0.1.10 (2026-12-18)

From Armin's 0.1.9 device log (branches 1 bubble, 3 voice/live text). Healthy behaviour
stays: low live queue, short finalPass, fast insert, update check on every open,
session hide/restore.

- Mid-sentence pause no longer cuts dictation: the endpoint was the full 2.3 s in the
  log, but it counts from the last *detected* speech frame and quiet speech/soft tails
  (speechMs only 970/670/1720 in several takes) started that clock early. Default
  trailing silence is now 3.0 s (still adjustable in Settings; the old 2.3 s default
  migrates once), the soft-tail bar is lower (42% of threshold, 80 ms confirm) and an
  intermittent soft tail decays instead of resetting, so quiet speech keeps the session
  alive. Simulated locally: 1 s and 2 s pauses resume, full 3.0 s silence stops.
- Stable head monotonic across native commits: stableWords fell 3 -> 1 and 7 -> 6 when a
  commit absorbed stable words, and hit 0 with settledWords=8 at finish. stableWords is
  now the total settled head (native + stable partial), never retreats within a take,
  and equals settledWords on the card.
- Bubble flicker: focus-loss grace 800 -> 1600 ms and a launcher package flashing
  through with the keyboard up (SSH -> com.miui.home -> SSH in the log) gets the grace
  instead of collecting at once. A real app switch or keyboard close still collects
  immediately.
- Telegram/Firefox device tests (0.1.9 log): bubble arrived with field+keyboard in
  ir.ilmili.telegraph (paste insert, insertMs=71) and org.mozilla.firefox (set_text),
  but Firefox insert took insertMs=231/targetMs=228 because verify re-read stale node
  text through its full waits. Verify now re-reads a fresh focused node and waits
  0/40/80 ms. A fully-selected address bar (194 chars) replaced by the dictated phrase
  is kept as typing semantics and now logged as replacedSelectionChars.
- Branches 3 and 4 stay open until the pause fix and a 20+ s sentence pass on 0.1.10
  device; no jump to branch 7.

## 0.1.9 (2026-12-18)

From Armin's 0.1.8 device logs (branches 3 voice/live text, 4 brand design, 6 release/update).
Healthy behaviour stays: insert successful without clipboard, 2.3 s endpoint exact,
stableWords monotonic, bubble collects on keyboard close.

- Live queue regression fixed: adaptive batches of 300/450/600 ms made each native
  re-decode heavier and the queue snowballed (first preview 2059 ms, avgMs=91,
  maxMs=867, queuedPeak=18, coalesced=242; second log avgMs=117, queuedPeak=16).
  Cadence is back to 100/150/200 ms with a 50 ms first push, and one drain merges at
  most 200 ms of audio instead of a whole 900 ms backlog.
- Finish-to-insert gap removed: finishMs=98 but finalPassMs=1236 — finish waited behind
  stale drain tasks on the single ASR thread. A finishing flag now makes queued drain
  tasks skip, and finishWaitMs/pipelineMs are logged separately.
- Trim aligned with the endpoint detector: sustained soft speech (quiet sentence tail)
  extends trim boundaries at 55% of the loud threshold (detector speechMs=2870 vs trim
  1900, trailingTrimMs=5380). The 2.3 s endpoint and 1 s mid-sentence pause stay safe.
- Update announcement on every open: the 6 h auto-check throttle hid a fresh release
  (auto-check skipped reason=throttle). Every open now checks the tiny version.json
  (60 s dedupe only); a dismissed update is announced again on the next open, and
  download/install still needs Armin's tap. Manual check stays.
- Brand palette: true deep navy dark theme #0A1F44 / surface #163468 / elevated
  #26508F (Armin approved 2026-12-18) in theme tokens, night window and preview card.

## 0.1.8 (2026-12-18)

- Insertion target is pinned at record-start and retried in fast safe rounds (pinned/cached/tree/live-focus) before any clipboard use; the user's clipboard is never overwritten when it could not be saved, and the pending card auto-retries immediately instead of waiting for a manual tap.
- Live pushes use an adaptive batch (300/450/600 ms by push cost) so the preview queue cannot run away; log metrics renamed for clarity (settledWords vs nativeCommittedWords, queuedPeakMs, batchMs, openTailWords).
- Focus-loss grace widened to 800 ms so the bubble flickers less; real keyboard close and app switch still collect it at once.
- Trailing-silence endpoint raised from 1.5 s to 2.3 s and made adjustable in Settings (1.2–4.0 s): a natural ~1 s mid-sentence pause no longer ends dictation, and a quiet sentence tail counts as speech instead of starting the silence clock early.

## 0.1.7 (2026-12-18)

From Armin's 0.1.6 device log (branches 1 bubble, 3 voice/live text, 4 brand design,
6 release/update). Healthy behaviour stays: first preview 847 ms, live and final both
144 chars, blipsIgnored=0, insertMs=58, bubble collects when the keyboard closes.

- Stable head monotonic: stableWords fell 8 -> 1 -> 13 across re-decodes. It now never
  retreats within a partial and grows by at most 4 words per re-decode, so the preview
  card boundary glides instead of flickering or leaping. Native commits still win.
- Live queue batched: queuedPeak=13, coalesced=55, maxMs=678 from pushing every 50 ms
  chunk. Audio now accumulates ~200 ms per native push (first push immediate, so the
  first preview stays fast), cutting re-decodes ~4x; finish drains a far smaller backlog
  and logs drainMs next to finishMs (0.1.6: finishMs=763, finalPassMs=1264).
- speechResumes counted 36 inside-word energy dips in one sentence; only a resume after
  a pause longer than the hangover counts now. Endpoint and threshold unchanged, quiet
  speech still confirms on a sustained 60 ms resume.
- Automatic update check on open (Armin's request, like TipsTopNetwork Android/Windows):
  throttled to once per 6 hours, announced in Persian/English with the new version,
  download/install only on his tap with progress and error shown, SHA-256 verified as
  before, "Later" dismisses. Manual check in Settings stays and is now bilingual.
  Update events log without user text.
- Brand palette: dark background #10233F / surface #1B3153 / surfaceHigh #213A5F
  (Armin's approved lighter dark palette, 2026-12-18) in theme tokens, night window
  background and the live-preview card.

## 0.1.6 (2026-12-18)

Full audit of Armin's 0.1.5 device log (branches 1 bubble + 3 voice/live text). What was
already healthy stays: `ready=true`/`standby=true`, noiseFloor 49/18, first preview ~1.4 s,
trailing silence exactly 1500 ms, keyboard-close collect, focus-loss hide, session hide
and restore, both inserts successful.

- Incremental final pass: the live session is finished instead of cancelled, and its
  transcript (full-context commits + finish re-decode of the open tail) is reused as the
  final text when it provably covers the take for the locked on-device profile — no second
  whole-recording decode after the endpoint silence (0.1.5 log: finalPassMs 1115/1776).
  Anything doubtful (auto routing, server profile, pack mismatch, missing tail audio,
  blank text) falls back to the whole decode, now logging per-segment times and the
  fallback reason. Live sentence-end/finish beam is the native default 4; mid-sentence
  refreshes decode greedy (`low_cpu`) so partials queue less (queued=4, maxMs=664).
- Progressive stable commit on the preview card: the partial head two re-decodes agree on
  is shown as committed (primary colour) with only the revising tail muted, instead of
  committedWords staying 0 until push 80/140 and then jumping. Native commits still win.
- Live tail no longer shaved: pending chunks drain before finish, so the finished text
  includes the sentence end the cancelled preview missed (liveChars 126 vs final 137).
- Insert fast path: the focused field is tried before refreshing the cached node or
  walking the window tree (insertMs=321); cached/tree candidates gather lazily on failure.
- Focus flicker grace: a momentary same-app editable-focus loss with the keyboard up
  (Chrome sample in the log) is held 500 ms and re-confirmed; app switches and keyboard
  close still collect the bubble at once.
- Blip accounting: `blipsIgnored` now counts only the final trailing silence, with
  `blipMs`, `blipPeakRms` and `speechResumes` alongside; threshold unchanged, quiet
  speech still confirms on a sustained 60 ms resume.

## 0.1.5 (2026-12-17)

Root-by-root fixes from Armin's two 0.1.4 device logs (branches 1 bubble + 3 voice/live text):

- Noise floor can no longer be poisoned by the user's own voice (0.1.4 log: noiseFloor=860,
  threshold=2100, quiet speech lost). Only genuinely quiet frames teach the floor, the first
  250 ms of microphone start-up teaches nothing, the floor is seeded healthy every session,
  hard-capped, rises slowly, falls fast, and never rises after speech is confirmed. The
  adaptive threshold caps at 2x the base (700) instead of 6x (2100).
- Readiness: the model and the next live session are pre-created when the bubble service
  starts and after every dictation, so the first tap starts with zero setup (`ready=true`,
  `standby=true` in the log). Dictation still starts by tapping the bubble; an optional
  auto-start-on-keyboard setting exists and defaults OFF.
- Live queue coalescing: queued chunks merge into one native push instead of piling up
  (0.1.4 log: queued=8, committed words frozen then jumping in a long sentence).
- Final pass: trim boundaries come from sustained speech runs, so isolated blips no longer
  stretch the decode across the whole take; long takes decode in pause-bounded segments
  (0.1.4 log: 24 s in one pass, decodeMs=3026).
- Keyboard close: a closing IME remnant (slid away / shrunk) is no longer read as an open
  keyboard, repeated close observations no longer postpone the hide, and a watchdog notices
  closes that deliver no final event. Closing the keyboard collects bubble + preview and
  ends any recording safely (speech finalised and inserted, empty take cancelled).
- Bubble visibility: shown only with a real open keyboard AND a currently focused editable
  non-sensitive field, in any app; merely opening an app never summons it.
- Diagnostics (no user text): initial RMS, first-speech time, noise-floor/threshold start
  and peak, trim lengths, segment count, keyboard-close reason with IME geometry, focus
  package and editable-focus state.

## 0.1.4 (2026-12-17)

- Branch 1 (bubble and insertion): drag the bubble and a clear ✕ appears at the bottom centre; dropping the bubble on it hides it for this keyboard session only. Closing and reopening the keyboard brings it back. The permanent bubble setting is untouched, releasing outside the ✕ leaves the bubble where it is, a short tap still starts/stops dictation, and dragging is disabled while recording/processing so dictation is never disturbed. Log events: `drag-start`, `hide-session`, `bubble-restored-next-keyboard` (no user text).

## 0.1.3 (2026-12-17)

Root-by-root audit of the 0.1.2 device log and screenshot (auto-insert confirmed working twice):

- Endpoint: isolated loud blips during trailing silence no longer reset the 1.5 s silence timer; resumed speech must be sustained (60 ms) to confirm. The log now reports `trailingActualMs`, `lastSpeechToStopMs` and `blipsIgnored` instead of only cumulative silence.
- Audio effects: automatic gain control and echo cancellation are no longer attached (AGC pumped the noise floor up on device and fought the VAD); noise suppression only. Recorder chunks are 50 ms instead of 100 ms.
- First live preview: the model and one live session are warmed when the bubble appears next to the keyboard, once per pack per process, with no microphone or standing cost.
- Bubble: round brand-blue disc with the ice-blue double peak in every state; recording shows an amber ring/wave instead of stretching into an amber egg. The live-preview card is compact (264 dp, 3 lines), hugs the bubble's side of the screen, and closes immediately on stop.
- Keyboard flicker: show debounce 50 ms, hide debounce 600 ms, so a brief IME window rebuild does not flicker the bubble.
- Final text: if the final pass shaves a short tail off the live transcript, the live tail is kept.

## 0.1.2 (2026-12-17)

- Fixed insertion failing with `findFocus(FOCUS_INPUT) returned null` on device: the target field is captured while the keyboard is up and before recording, and insertion tries the focused node, then the captured node (refocused first), then an editable node from the active window tree. Clipboard is only the logged last resort, with the previous clip restored after a successful retry.
- Silence auto-stop now inserts by itself (1.5 s endpoint): tap the bubble once, speak, go quiet, and the text lands in the field. A second tap is only an early manual stop.
- If insertion still fails, the dictated text stays on a card with «درج دوباره» (retry) and «کپی متن» (copy) instead of being lost.
- Insert verification checks immediately before waiting, and `insertMs` now measures insertion only (the 0.1.1 metric included the final pass).

## 0.1.0 (2026-12-17)

- TipVoice starts as its own project: a fork of Dewtype (GPL-3.0-or-later) that keeps your own keyboard (for example Gboard) and adds a floating dictation bubble beside it.
- Live text preview on the bubble while you speak; the final text is inserted once, cleanly.
- Persian by default: one offline Persian profile (en-fa pack, Persian locked), no server profile created. Spoken punctuation, ZWNJ half-spaces and Persian digits are cleaned before insertion.
- TipsTopNetwork brand design: double-peak logo, brand tokens, Vazirmatn/Rubik fonts, dark and light themes, Persian strings.
- Diagnostics contain counts and insertion path only; dictated or field text is never stored in them.
- In-app updates from the rolling `latest` GitHub release, verified by SHA-256 before the system installer opens.

## 0.6.1 (2026-12-05)

- Fixed: every recording that was not a plain WAV (m4a, mp3, ogg/opus, amr, flac, and so on) failed in the Files tab with "Could not open the file". The decoder gave up before it reached the phone's audio codecs. These files now transcribe. A job that already failed can be resumed from its screen.
- Fixed: the keyboard-aware bubble could stop working right after an install or update because the accessibility service crashed while starting. It now starts normally.
- Recordings shared to TipVoice from another app are copied into TipVoice's own storage first, so a job still has its file when it starts later in the background. A lost file now says so, with what to do, instead of a generic error.

## 0.6.0 (2026-12-05)

- The bubble no longer asks for a server when you tap or hold it to dictate. On-device recognition is enough, including after an upgrade that still has old Own-server profiles. If nothing usable is set up, the bubble opens **Download a language** instead of a server prompt.
- New **Files** tab: transcribe a recording, such as a meeting, a lecture or a voice note. Pick it in the tab or share it to TipVoice from a recorder or file app. Reads m4a/aac, mp3, ogg/opus, wav, flac, amr, 3gp and webm, and videos with sound.
- Each job uses a profile, on this phone with tinyasr or on your own server, and can be locked to one language. Long files are split at pauses, transcribed piece by piece with the transcript filter, and keep a timestamp for each paragraph. Cleanup through the profile's model is optional and off by default.
- Jobs run in the background with a progress notification and Cancel. If TipVoice is stopped, the job resumes from the last finished piece.
- The result can be edited, shown with or without [hh:mm:ss] timestamps, copied or shared, and exported as TXT, Markdown (with timestamps as headings or inline) or Word (.docx). Right-to-left text such as Persian is laid out correctly in all three. The DOCX writer is TipVoice's own, with no extra libraries.
- Past jobs stay in the Files tab, where you can rename and delete them.

## 0.5.0 (2026-12-05)

- On-device speech recognition is now the default, with tinyasr built into the app. First run asks for your languages and downloads the matching pack; packs can be downloaded, cancelled and deleted in Settings → Language packs. 23 languages in 12 packs.
- Each profile chooses its engine: On this phone or Own server. Server fields show only for Own server; existing server profiles keep working.
- The bubble follows the soft keyboard: it shows when the keyboard is open, so web text boxes that never report themselves as editable get it too.
- License: TipVoice is now released under the GNU General Public License v3.0 or later (GPL-3.0-or-later). Releases up to and including 0.4.0 stay available under the MIT License. The MIT notice for the Handy-inspired design is kept in NOTICE, and the dependency audit is in docs/THIRD_PARTY.md.
