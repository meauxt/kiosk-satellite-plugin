# Donetick Tasks for Kiosk Satellite

A family task board for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite), backed by [Donetick](https://github.com/donetick/donetick).

## Task board

- Horizontally scrolling user chips with profile photos (initials as a fallback).
- Automatic compact layout below 600 scaled dp wide or 480 scaled dp tall: smaller chips and stacked task details with side-by-side actions. Task count and last-update time live in the toolbar (beside Refresh on tablets, under the title on phones), not a separate summary row. Chips and status scroll with the agenda on phones; the toolbar and section jump controls remain available.
- Tap a user to show their tasks; **Everyone** shows the whole circle. Unassigned tasks have their own filter when present.
- Task names, current owners and local due dates/times.
- Overdue first, then Today, Tomorrow, Later and No due date. Tap a section heading to collapse/expand it; its count always includes hidden tasks. Collapse state survives refreshes and layout changes while the board is open. The horizontal section shortcuts jump to and expand a group. Empty sections are omitted; dates use the kiosk timezone.
- Kiosk Satellite's native colors, light/dark theme, Rubik typeface, card/row radii, pill buttons and ripples, with calendar-inspired tinted chips and agenda rows.
- Automatic refresh (60 seconds by default), manual refresh and cached-first startup. Last-known tasks appear while refreshing and during connection failures; a notice identifies stale data.
- Members and chores load in parallel. The task list recycles visible rows, and photo updates do not rebuild tasks.
- Complete or skip tasks as the selected user, including face-selected users, with confirmation. Everyone and Unassigned cannot submit actions.

### Selection and feedback

The active filter is stated in more than one way at once, so there is never a question about whose tasks are on screen — and, since actions submit as that user, whose name an action goes out under:

- The selected chip is filled in the person's colour, outlined, raised, check-marked, and its name turns bold with its count in a solid badge. Unselected chips stay quiet and outlined.
- The toolbar names the filter in words — **Mo's tasks**, **Everyone's tasks** or **Unassigned tasks** — above the task count, the overdue count and the time of the last update.
- Selecting a filter settles the chip with a short scale, scrolls it into view and cross-fades the agenda, so an automatic selection is as visible as a tap. The rail keeps its scroll position and never rebuilds for a background refresh, so photos arriving or a refresh landing cannot move the chips.
- A **Recognized** badge appears next to the filter name while the selection came from face recognition rather than a tap.
- Chips and buttons carry the host's ripple. The board fades in and out instead of snapping.
- **Refresh** reads *Refreshing…* and is disabled while a fetch is in flight. Failures state the problem in an error-tinted notice with a **Retry** pill — including setup problems (missing token, invalid URL) and an unconfirmed task action, rather than an endless load.
- The first load shows placeholder rows, and a filter with nothing left to do shows a centered **All clear** / **Nothing to do** state rather than a blank list.
- Overdue rows carry an error wash and stripe, and say how late they are ("3 days late"). Section headings are uppercase with their count.

## Requirements

- Kiosk Satellite **2026.12.2 or newer**, on a device with a screen; Android 7/API 24 or newer.
- A reachable Donetick server and an API token belonging to the circle you want to display.
- Where scoped tokens are supported, grant **`chores:read`** and **`circle:read`**.
- **Donetick's external circle-members endpoint currently requires Plus access.** This is enforced by Donetick, including its external API middleware. A 403 may mean missing Plus access, missing token scopes or the wrong token circle. Check your server's version/configuration.

Only chores visible to the token's owner are returned. A token does not bypass Donetick privacy rules. `assignedTo` determines the current owner; the rotation pool in `assignees` does not make a task appear under every possible assignee.

## Install and configure

1. Build locally (below), or obtain the ZIP from a published release.
2. On the kiosk or in Remote Admin, open **Plugin Manager → Developer Tools → Install from ZIP** and choose `dist/donetick-0.2.0.zip`.
3. Review/trust the plugin and open its settings:
   - **Donetick URL:** defaults to `https://api.donetick.com`. For self-hosting, enter your server origin, optionally including a reverse-proxy prefix, e.g. `https://home.example/donetick`. Do not append `/eapi/v1`.
   - **Donetick API token:** create a token in Donetick and paste it into the secret setting. This is not your login password or a GitHub token.
   - **Refresh interval:** seconds, clamped to 30–3600.
   - **Open task board when enabled:** on by default.
4. Enable the plugin. Use **Show Donetick tasks** to reopen the board after closing it.

Commands can be added to the Kiosk Satellite drawer, gestures or Home Assistant through the plugin's command settings. Dashboard links:

```text
ks://plugin/donetick/show
ks://plugin/donetick/hide
ks://plugin/donetick/toggle
ks://plugin/donetick/refresh
```

Assign **Toggle Donetick tasks** to a gesture to open and close the board with the same gesture. Show always opens (or keeps open); Hide always closes.

The board is a native, full-screen overlay. Opening it dismisses the active screensaver, wakes the display and resets the idle timer (requires the declared `host.control` permission; review/trust the added permission when updating). The screensaver can still return normally after inactivity. Close or Android Back dismisses the board without disabling background refresh. It respects the host's menu/lockdown layering. User selection lasts for the current plugin session and resets to Everyone when configuration changes.

## Optional recognized-person filtering

**Automatically filter by recognized person** is off by default. Enable it to select a person's Donetick tasks when Kiosk recognizes them. It does not open a closed board.

1. Set up Kiosk Face Recognition through Ground Control with Vision Match. On Ground Control's People page, link each recognized person to their Home Assistant person (for example, `person.mohamad`).
2. Enable the plugin's automatic-filter toggle.
3. Add a **Recognized person to Donetick user** row: select a Home Assistant person from the person entity picker and pick a Donetick user, shown as **Mo (id: 1)** using the circle member's display name (username as fallback). Choices load with tasks; use the picker's Refresh button to reload them. Existing numeric mappings keep working. The setting stores `userId`, not the circle-membership row's `id` or the display name. Invalid or duplicate person mappings are ignored. On older hosts without the picker, enter the numeric user ID manually.
4. Optionally adjust **Return to Everyone after person leaves** (5–300 seconds, default 30).

Kiosk's primary recognized person supplies the candidate when several people are in view. A candidate must remain primary for **3 seconds** before any action; rapid recognition changes restart that delay. The first stable mapped person is selected automatically, unless you have manually selected a filter.

Once someone is selected, a different stable person never silently replaces them. A theme-matched recognition card floats at the bottom left of the task board, showing the person's avatar and name, **“Switch tasks?”**, a filled **Switch** button and a **Not now** decline. It slides up, and a bar across the bottom of the card runs down over the **5 seconds** it is valid, so the window is visible rather than a surprise. Only tapping Switch changes the person; Not now dismisses it immediately, and expiry dismisses it without changing the filter. Both are declines, so that person is not prompted again until they leave and return. This confirmation applies even more than 10 seconds after the previous switch. The SDK does not expose Kiosk's stock recognition toast, so this is a plugin-owned native prompt. It overlays the agenda without resizing it, and bottom scroll padding keeps the last task reachable.

Repeated events do not extend or repeat a prompt. A person must stop being primary for at least 3 seconds and return before another prompt is allowed. Candidate changes, unknown/unmapped recognition, closing the board, or a manual filter tap dismiss the prompt; an expired/stale Switch tap cannot switch users. A closed board never opens itself or silently switches between users.

Unknown/unmapped people never select a user. If recognition clears, becomes unmapped, or is disabled, an automatic selection returns to Everyone after the configured departure delay. Recognizing a mapped person during that delay cancels the reset. Kiosk itself may take a few seconds to clear recognition. Tapping a user, Unassigned or Everyone overrides automatic selection and cancels any pending prompt; manual selections do not time out, and another recognized person still needs a Switch tap to replace them.

Turning the toggle off restores ordinary manual filtering and resets to Everyone. No recognition subscription is used while off. The manifest still declares `host.read` and `face.recognition` so Kiosk can show the permissions before installation; this requires a newer Kiosk version even if the feature is off. The plugin reads identity events only: it never starts the camera, receives face images, or stores biometric data. Face images and Home Assistant person IDs are not sent to Donetick. Task actions send the selected Donetick user ID. Face selection is personalization, not authentication; Everyone and manual user filters remain accessible, so only enable this on a trusted shared kiosk.

## API and security

The plugin reads members and tasks with GETs against:

```text
/eapi/v1/circle/members
/eapi/v1/chore
```

Complete and Skip use `POST /api/v1/chores/{id}/do` and `POST /api/v1/chores/{id}/skip`, with `X-Impersonate-User-ID` set to the selected Donetick user ID. These routes accept API tokens and require a server version supporting multi-auth and impersonation. The token owner must have admin/manager impersonation rights in the same circle; server-side task permissions still apply. Grant write permissions too where scoped tokens are enforced. No fallback to the token owner is attempted.

Task cards use soft person-tinted backgrounds inspired by Kiosk's calendar schedule. **Complete** is a filled pill button; **Skip** is an outlined pill, both with touch feedback and 48 dp minimum height. Select a person, tap **Complete** or **Skip**, and confirm the task and actor. A selection change while the dialog is open cancels submission. Actions are serialized and never automatically retried. The submitted task shows **Completing…** or **Skipping…** until the request/refresh finishes; all task actions remain disabled during submission. A failed or uncertain action restores the labels but keeps actions disabled until a successful refresh. After a confirmed successful action, a matching bottom-left card shows **Task completed** or **Task skipped** and the task name for 5 seconds, with no button. If a user-switch prompt is also visible, the confirmation stacks above it. Failed or uncertain actions never show success. Tasks refresh after success, so recurring chores may reappear at their next occurrence. An uncertain result or failed post-action refresh disables actions until a successful refresh; check the updated task before retrying.

Authentication uses Donetick's **`secretkey`** header. API redirects are not followed, so configure the final server URL. HTTPS is strongly recommended; explicitly configured HTTP servers send the token unencrypted. TLS certificates are validated normally; private/self-signed certificates must be trusted by the device.

The latest successful task/member snapshot is saved in the host's private plugin data directory, preserving its original update time. The cache contains task names, member names/IDs and avatar URLs, but no API token or photo files. It is isolated by server and credentials and discarded when these change or the cache is corrupt. Clear plugin data or uninstall to remove it. Hosts without private storage fall back to in-memory data only.

Response sizes and network timeouts are bounded. Credentials and response bodies are not logged. Tokens are sent to the configured server and same-origin avatar URLs only, never to external photo hosts. HTTPS-to-HTTP avatar downgrades are refused. Photos are decoded off the UI thread, downsampled, cached in memory (up to 32), and never required to display tasks. Unsupported, redirected or inaccessible photos fall back to initials.

Completed one-off/archived/inactive tasks and pending-approval tasks are excluded. Completed recurring chores remain visible at their **next** scheduled occurrence, as provided by Donetick. Invalid/missing due dates are treated as undated. Dates use the kiosk's timezone and locale. This version lists top-level chores, not subtasks.

## Development

Requires Python 3, JDK 17+ and the Android SDK with platform 35 and build-tools. No Gradle installation or production third-party dependency is needed.

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk" # adjust for your machine
# export JAVA_HOME=/path/to/jdk                # if needed
python3 tools/test.py
python3 tools/build.py --android-platform 35
```

The build writes the installable ZIP, release manifest and checksum under `dist/`. The SDK is a compile-time dependency only and is not packaged into the plugin's DEX.

Tests cover parsing, filtering, due-date ordering, RFC3339/timezones, empty/malformed payloads, URL validation, real parallel local HTTP requests, authentication, errors, response limits, cancellation, token isolation for external avatars, cache round-trips/account isolation/corruption/size limits, user-picker labels and the board's wording (filter titles, counts, lateness, possessives, empty and progress states). Tests download a SHA-256-pinned `org.json` JAR from Maven Central to substitute for Android's runtime JSON implementation. For offline tests, set `JSON_JAR` to an existing `json-20240303.jar` (the same checksum is verified). The test JAR is never shipped.

### Device smoke test

The JVM tests do not render Android views. Before publishing, install the ZIP on a kiosk and verify:

- A real account loads members/photos and chores, with correct owner filtering.
- Restart online/offline: cached tasks appear with their original update time before refresh completes. Changing server/token never displays another account's tasks or names.
- Large task lists scroll smoothly; photo completion does not reset the task list's scroll position. Compare cold-start and cached-start load times on the device.
- Mapping picker shows display names with IDs, preserves existing numeric mappings, and Refresh updates choices on the kiosk and in Remote Admin.
- Complete and Skip with a manually selected and face-selected user: history records that user; recurring tasks advance and one-off tasks disappear. Confirm a selection change cancels an open action dialog.
- Everyone and Unassigned disable actions; double taps do not duplicate writes; denied impersonation and connection failures show an error and require refresh before retrying.
- Everyone, a single user and Unassigned; a user with no tasks; a circle with no chores.
- Selection feedback: the active chip is unmistakable in light and dark (fill, outline, raise, check, bold name, solid count), the toolbar filter line names it, tapping it settles and cross-fades the agenda, and a chip selected off-screen scrolls into view. A background refresh or an arriving photo must not scroll, rebuild or re-animate the rail, and must not move neighbouring chips. Confirm this in both compact and tablet layouts.
- Placeholder rows on a cold start, the Retry pill on a failure (bad token, offline, unconfirmed action), Refresh reading Refreshing… during a fetch, the All clear/Nothing to do states, and the overdue wash/stripe with its lateness text.
- Overdue, Today, Tomorrow, Later and undated sections in the kiosk timezone, including midnight/DST boundaries. Collapse/expand each heading, jump to a collapsed group, and verify counts and user filters. Collapse state should survive refresh, theme changes and resizing.
- Light/dark mode, Scale UI, narrow/landscape screens and long names.
- Phone portrait (360–430 dp wide) and short landscape: compact chips, toolbar task count/update time, readable task names/dates, reachable Complete/Skip controls, and chips/status scrolling offscreen with the agenda. Section shortcuts should stay accessible and scroll horizontally. Rotate/resize between compact and tablet layouts; confirm filters, notices and face-switch prompts still work. Check large system fonts and a 10-inch tablet for regressions.
- Slow action responses: only the submitted task shows Completing…/Skipping…; all actions are disabled, and recycled rows never retain another task's loading label. Verify success feedback, request failure, and a successful request followed by failed refresh.
- Failed token, Plus/scopes denial, offline refresh and recovery.
- Close, Back, show command, screensaver, disabling and changing settings during a fetch.
- Show while the screensaver is active (including with the board already open underneath): screensaver dismisses and the board appears. Map Toggle to a gesture: first gesture opens a closed board and dismisses the screensaver; next gesture closes it. Back/Close followed by Toggle opens it again. Verify normal idle screensaver activation still works.
- Face filtering off; first stable mapped recognition after 3 seconds; a passerby for less than 3 seconds; alternating primary people; another stable person both within and after 10 seconds of the previous switch.
- Floating recognition card in light/dark themes and narrow screens: avatar/name render correctly, the countdown bar runs the full window, Not now dismisses without switching, Switch changes users, 5-second expiry does not, repeated recognition does not extend/repeat it, and a brief recognition flicker does not re-arm it. Verify a person leaving primary recognition for at least 3 seconds and returning can prompt again.
- Candidate changes or departure during a prompt; stale/late Switch taps; manual user/Everyone/Unassigned selection; departure reset and recovery; closing/reopening, disabling or changing settings while a dwell/prompt/reset is pending. Face-event delivery and Android timer/view integration require this device check.

### Releases

Bump the version in `kiosk-satellite-plugin.json` before committing a release:

```sh
python3 tools/bump_version.py patch       # 0.1.2 -> 0.1.3
python3 tools/bump_version.py minor       # 0.1.2 -> 0.2.0
python3 tools/bump_version.py major       # 0.1.2 -> 1.0.0
python3 tools/bump_version.py 1.0.0-beta.1 # set an explicit version
python3 tools/bump_version.py minor --dry-run
```

Each example starts from `0.1.2`. Minor and major bumps reset lower components; calculated bumps remove any prerelease suffix. The script preserves manifest formatting and does not commit, tag, push, or publish.

Publish a stable GitHub release from a version tag such as `v0.1.0`. `.github/workflows/build.yml` tests and builds the tagged source and attaches the manifest, ZIP and SHA-256 file using `github.token`, as Kiosk Satellite requires. Do not manually upload release assets. The tag version overrides the source manifest's development version.

## Source and license

Apache-2.0. `sdk/` and the packaging/validation tools are from the Apache-2.0 [Kiosk Satellite Community SDK](https://github.com/jxlarrea/kiosk-satellite-plugins). The board is independently implemented using native Android views and the public SDK, not copied Flutter calendar code.
