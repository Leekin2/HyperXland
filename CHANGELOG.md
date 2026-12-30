# Changelog

## 1.1

**xHyperIsland is now HyperXland.** Same app with a new name. Install it over 1.0; your settings stay.

### New
All of these are off by default.
- **Quick replies:** up to three ready answers, sent with one tap
- **Recent messages:** the last unread messages of a chat in the island card and the reply box
- **Keep until read:** the island stays until you have read the message
- **Call island:** calls from apps such as WhatsApp and Telegram
- **Hotspot island:** connected devices and current speed
- **Hide status bar:** a clean top edge; the camera, microphone and location indicators stay visible
- **Clock and status bar icons:** change their size, height and distance from the edges

### Improved
- Home, Apps and Settings are simpler and easier to find your way around
- New ready-made look: **Soft glass (iOS style)**, by RRRick777
- The screen recorder island has moved to More islands, shows a camera icon and has a red stop button
- The original blue-purple app icon is back

### Fixed
- The screen recorder island now appears on China ROMs, and turning it on no longer needs a manual restart of the recorder
- The outer glow no longer slips to the side of wide islands, and with three islands each one keeps its own color
- Privacy island: even spacing on both sides and more room next to the front camera
- Notifications with only a title no longer show the same text twice
- The big island stays centred next to a small island with a custom width
- The status report tells you when HyperOS' own island is switched off or blocked by a modified System UI plugin

## 1.0 (first public release, beta)

Compared with the 0.1.8 test version:

- One-time code notifications that already carry their own "Copy code" button (such as WhatsApp) now keep only a single Copy button on the island and card, leaving room for another app button while leaving the original notification in the shade untouched.
- Long scrolling messages now stay on the island until their last character passes (capped dynamically up to 60 s + 5 s margin per pass according to text width, CJK width and scroll speed, and cut off cleanly at the cap instead of stalling).
- Download cards now show both downloaded progress and remaining time together (reading app-provided time from fields such as Chrome's sub-text and Google Play's text, adding percentage from the progress bar when missing, or estimating a smoothed remaining time in all 13 languages when the app omits it).
- The paused download island (Resume / Cancel) also appears when another system app started the download process, no longer disappears when the download thread writes one last update right after Pause, and it does not come back after a quick Cancel.
- Long button titles such as "Manage Notifications" are written smaller on the card instead of being cut off.
- Reply and floating-window buttons now scope their `PendingIntent` to both notification key and chat id (with bounded cleanup) and ignore taps for 700 ms when an open card switches to another chat or app, keeping the card on screen without adding delay to fresh cards or same-chat updates.
- Hardened download/progress/code regexes against Android ICU backtracking, restricted synthesized ETA to known transfers, preserved RTL Arabic percentages, thousands-separated sizes and long status sentences, avoided duplicating title percentages, and ignored leading emojis on duplicate code-copy buttons.
- Paused download overlays now track their own paused download ids independently from other active downloads, no longer revive forgotten rows on a fresh provider process, and coalesce delayed observer reconciles.
- Gemini's replies open the island now. They were taken for your own messages, because Gemini uses the same name for itself and for you.
- Fixed stock outer-drawable reapply after `SOFT → DEFAULT` transitions, aligned `IslandTime` marquee pass budgets with `MarqueePace` (including `fontScale`), and cached the marquee island ancestor lookup during active scrolling.

## 0.1.8 (test version, never published here)

First version. Thanks to 1812z, the developer of HyperIsland, whose open-source code this project started from.

### New
- Message rules rebuilt for global apps: conversation notifications, group summaries, muted chats, old and repeated messages, edited and deleted messages.
- Made for Global and China ROMs, HyperOS 3 and 4, without a special System UI plugin or HyperCeiler.
- The app's own notification is never changed. If the island cannot be shown, the normal pop-up appears.
- Reply from the island, one-time codes with a Copy button.
- Result of a finished or failed download is shown once. Downloads of unknown size are shown by name, without a progress ring.
- In full screen, where HyperOS hides islands, the app's normal pop-up appears instead of nothing.
- Settings, app selection and setting sets of another island module can be taken over with one tap. API keys are not copied.
- Most extras and all hiding rules switch on and off at once, without restarting System UI.
- New home, Apps and Settings pages: fewer things on each screen, settings grouped in short cards with a search box, everything else under "Advanced".
- Arabic, Persian, Urdu and Hebrew texts are no longer cut off at their first letter, and scrolling text moves in reading direction.
- Ready-made looks: "HyperOS" or "iOS style" with one tap. Your own sizes are kept and can be chosen again.
- A card you have opened stays while you read it, for up to a minute, instead of closing when the island's time is up.
- "Stay until the text has passed" never keeps an island longer than about 20 seconds.
- Long message text scrolls by default (at 57 dp/s scaled to the screen) and waits for one full pass before closing, without closing earlier than the normal time or ever getting stuck (capped at `max(normal, 20 × loops) + 5` s).
- Fixed two-step suspended `updateBigIslandView` updates on HyperOS 3.0.303+ and HyperOS 4 so scrolling starts reliably, short messages close at their normal timeout instead of staying for 25 s, and aliased channels in Island Card mode are recognized (`hyperisland_channel_id`).
- Text that fits on the island no longer sets off an endless layout loop while scrolling is switched on; it made System UI stutter and the island close late.
- Scrolling island text pauses while the island is hidden and goes on from the same place, and no longer wakes up every display frame while the text stands still.
- Island text alignment no longer retains views strongly inside its weak registry or stacks layout/attach listeners when recycled island holders rebind.
- Liquid Glass takes no more screen captures while the island is hidden or the screen is off, and goes on when it is back.
- Charging island: switching the setting off, blocking the island, or returning duration to default now dismisses an extended charging island; unreadable current readings no longer refresh the sample timestamp, and custom left-side values no longer overwrite the fallback stock label.
- Reply box: "Copy text and open chat" still opens the matching chat when the in-memory reply record has been evicted, without ever opening another chat.
- Status report now shows effective message island settings, records unexpected non-user source removals within 30 s (`GONE`), and separates missing reply records from real `CanceledException` while naming the `PendingIntent` target kind (including service / foreground service).
- You choose how long the microphone, camera and location island stays open (2 to 10 seconds).
- The home page asks System UI whether the module really runs there. After switching it on or updating it, the page says that a restart is needed and offers the button.
- Readable text on glass: on light pages the island's text turns dark, like the status bar. Choosing a glass look switches this on, and a switch next to it turns it off.
- Status report for testers, without message text.
- 13 languages; the app opens in the phone's language and falls back to English.
- A crash guard: when System UI crashes within a minute of its start, or three times in ten minutes, the module switches itself off. This happens before LSPosed turns off all your modules.
- The restart button waits when System UI has only just started. LSPosed would take a second quick restart for a crash and turn off every module until the phone restarts.
- If LSPosed is already in that safe mode, the app says so and offers to restart the phone. The status report names it as the cause.
- With "Island card" switched on, the card in the notification shade follows every update, but the island opens only for a new message. Your own reply or a silent update no longer opens it again. Muted chats, low-priority channels and Do Not Disturb keep it closed, too.
- One-time codes work with "Island card", too: the island shows the code, the card shows the whole message.
- The buttons on a card in the notification shade work, too: the reply box opens above the shade, and opening the chat or the floating window closes the shade.
- The reply box belongs to one chat. Some apps use a single notification for all chats; when someone else writes while you type, your text never goes to that person.
- WeChat: where Android Auto is installed, "Reply" works without another module, through the reply WeChat offers to cars (not tried with the real app yet).
- If a reply cannot be sent, the module tries once more with the reply button the notification has now. Apps may replace that button when they update a notification. The status report names the reason if it still fails, and a button copies your text and opens the chat.
- "Xiaomi reply box" (off by default): Telegram, WhatsApp and most other apps get Xiaomi's reply box and buttons in the notification panel. If the app does not show your reply there, the module adds it. Taken over from XApps; when it is on there, too, everything is applied once.
- Charging island: the live power now shows on chargers below 50 W, too, and follows the charger every second while the island is visible.
- Music island (off by default): the bars move with the sound of the song itself, in any player. They rest while the song is silent, muted or paused, and nothing is captured while the screen is off. Where a phone or an app does not hand out its sound, HyperOS' own animation stays. Partly taken over from XApps; keep only one of the two switched on.
- Percent signs and decimals on islands and cards follow your language ("%96" and "1,8 W" in Turkish). Progress written in Arabic, Persian or Indian digits is understood, too.
- New minimalist black-and-white speech-bubble app icon across the launcher, themed monochrome icon, splash screen, onboarding and About pages, with a subtle border on dark backgrounds.

### Fixed
- The clipboard notice can really be shown as an island; the library it needs could not be loaded before.
- Wi-Fi tile "disconnect only": no longer touches saved networks, and the pause ends when you pick a network.
- Swiping an island away with "Delete notification" removes the app's notification, too.
- Bluetooth island: battery level of the right device, one island for devices with two radios, paired devices only, no hardware address on the island.
- Microphone, camera and location island: appears with the default options, icons no longer slide under the text.
- Home Assistant and heart rate: start after a backup is restored, stop at once when switched off, reconnect with growing pauses.
- Home Assistant: the access token is only sent to your own server; servers at home work over plain http and on Android 17; an island no longer stays behind when its condition ended while it was being prepared; a device card without a picture shows the rule's icon, and a changed picture is fetched.
- The width of an island on screen follows text and icon size settings at once.
- Fast updates of a running job keep the newest state instead of being dropped by Android.
- "Hide while the app is open" also covers islands made from notifications. The rule for a pinned screen is no longer reversed and follows at once when a screen is pinned.
- A running job that starts again after its notification was removed shows its island again.
- The app list is sorted by the rules of your language, and system apps you have chosen are always listed. So are well-known apps that come with the phone, such as Gmail, Messages and Maps.
- Texts and times on the persistent island and the charging card are translated.
- Screen recorder island: follows the recorder's own switch for showing the island in the video.
- HyperOS 3 on Android 15: the normal pop-up next to the island is held back, and the charging island, the music island and the pull bar options are supported (checked against the system files, not on a device yet).
- HyperOS 3: the face unlock island no longer disappears early, and the privacy dot can be hidden (checked against the system files, not on a device yet).
- "Reply", "Copy" and "Floating window" close the island in "Island card" mode as well. Before, the open card stayed on top of the reply box.
- HyperOS 3: closing an island keeps the card in the notification shade, and hidden islands of the counter and the persistent island stay hidden (run against the system's own classes, not on a device yet).
- Options that a HyperOS or Android version cannot support are greyed out and say what they need.
- Xiaomi's Messages app: the counter in front of the text ("4 messages | ...") is no longer shown on the island.
- The "inverted" color of the single-island indicator can be seen on a dark island.
- Colors that follow the status bar work as soon as you choose them. Before, text stayed white on light pages until System UI was restarted.
- "Single-color glow" works without choosing a color first.
- Dark text for light pages: numbers and timers keep it when they change, symbols in a color of their own keep that color, and everything gets its own color back when the option is switched off.
- Changing a setting no longer stops a text that is scrolling, or leaves its island on screen.
- Music island: live spectrum no longer blocks the System UI main thread on the capture lock, applies album-cover colors on HyperOS 3.0.3–3.0.7 (`colorTertiary`/`colorPrimary`), stops retrying after repeated capture errors, and resumes the stock Lottie animation when switched off.
- Charging island: persistent and long custom durations on 50 W+ chargers no longer close after 5–10 s, update the percentage after the animation finishes, and still dismiss when unplugged; stale wattage is no longer kept across charges or when power is unknown, and fixed-width text holders are handled properly.
- Xiaomi reply box: added HyperOS 3 / Android 15 fallback when `RemoteInputViewInjectorImp` is absent (checked against system files, not on a device yet).
- UI polish across all app pages: fixed clipped status text on narrow screens with large fonts, raised warning/restart text contrast in light mode, enlarged small touch targets to 48 dp, matched page titles and spacing across cards, showed live color swatches on color rows, preserved search/filter/selection state across rotation and backgrounding, exited app selection mode on Back, and removed outdated System UI restart wording from Heart Rate Island.
- Three-island layout: cleared queued extras when the screen is too narrow even without portrait-compact mode, kept three-island placement working with narrow fixed-width islands, fixed swipe preview and spring-back reset on release/cancel/mid-gesture interruption, and refreshed non-full-row and mixed SOFT/default materials cleanly (verified with unit tests and dry-run hooks, not on a real HyperOS device yet).
- Island materials and transition visuals: resolved each background view's own state before falling back to `lastIslandType`, synchronously released SOFT outer-drawable suppression and restored suppressed stock drawables on transitions to default/other materials, preserved transition blur/image drawables across `updateBackgroundBg` and GC via `ConstantState` fallback, refreshed all transition materials (Gaussian, Highlight, Liquid, SOFT, custom image) after Folme `onBegin`, cleared stale `NO_FAKE_SLOT` on hide, and released hidden fake blur layers (verified with unit tests and dry-run hooks, not on a real HyperOS device yet).
- Island width calculation: fixed tablet fixed-width resizing (`PadHelper` `area_margin` handling without zeroing content), requested immediate remeasure when fixed width is enabled for an already-shown keep/pet island, and triggered remeasure on changes to all four width settings (`min`, `max`, `smallWidth`, `smallOffset`).

### Removed
- Statistics, announcements, cloud presets and the update server of the original project.
