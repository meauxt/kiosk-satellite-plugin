# Donetick Tasks for Kiosk Satellite

A read-only family task board for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite), backed by [Donetick](https://github.com/donetick/donetick).

## Task board

- Large, horizontally scrolling user chips with profile photos (initials as a fallback).
- Tap a user to show their tasks; **All** shows everyone. Unassigned tasks have their own filter when present.
- Task names, current owners and local due dates/times.
- Overdue first, then upcoming by due date; undated tasks last. Headings separate Overdue, Today, Upcoming and No due date.
- Kiosk Satellite's native colors, light/dark theme and Rubik typeface, with calendar-inspired tinted chips and agenda rows.
- Automatic refresh (60 seconds by default), manual refresh and cached-first startup. Last-known tasks appear while refreshing and during connection failures; a notice identifies stale data.
- Members and chores load in parallel. The task list recycles visible rows, and photo updates do not rebuild tasks.
- No task modifications or completion actions.

## Requirements

- Kiosk Satellite **2026.12.2 or newer**, on a device with a screen; Android 7/API 24 or newer.
- A reachable Donetick server and an API token belonging to the circle you want to display.
- Where scoped tokens are supported, grant **`chores:read`** and **`circle:read`**.
- **Donetick's external circle-members endpoint currently requires Plus access.** This is enforced by Donetick, including its external API middleware. A 403 may mean missing Plus access, missing token scopes or the wrong token circle. Check your server's version/configuration.

Only chores visible to the token's owner are returned. A token does not bypass Donetick privacy rules. `assignedTo` determines the current owner; the rotation pool in `assignees` does not make a task appear under every possible assignee.

## Install and configure

1. Build locally (below), or obtain the ZIP from a published release.
2. On the kiosk or in Remote Admin, open **Plugin Manager → Developer Tools → Install from ZIP** and choose `dist/donetick-0.1.2.zip`.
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

The board is a native, full-screen overlay. Opening it dismisses the active screensaver, wakes the display and resets the idle timer (requires the declared `host.control` permission; review/trust the added permission when updating). The screensaver can still return normally after inactivity. Close or Android Back dismisses the board without disabling background refresh. It respects the host's menu/lockdown layering. User selection lasts for the current plugin session and resets to All when configuration changes.

## Optional recognized-person filtering

**Automatically filter by recognized person** is off by default. Enable it to select a person's Donetick tasks when Kiosk recognizes them. It does not open a closed board.

1. Set up Kiosk Face Recognition through Ground Control with Vision Match. On Ground Control's People page, link each recognized person to their Home Assistant person (for example, `person.mohamad`).
2. Enable the plugin's automatic-filter toggle.
3. Add a **Recognized person to Donetick user** row: enter the `person.mohamad` entity ID and pick a Donetick user, shown as **Mo (id: 1)** using the circle member's display name (username as fallback). Choices load with tasks; use the picker's Refresh button to reload them. Existing numeric mappings keep working. The setting stores `userId`, not the circle-membership row's `id` or the display name. Invalid or duplicate person mappings are ignored. On older hosts without the picker, enter the numeric user ID manually.
4. Optionally adjust **Return to All after person leaves** (5–300 seconds, default 30).

Kiosk's primary recognized person supplies the candidate when several people are in view. A candidate must remain primary for **3 seconds** before any action; rapid recognition changes restart that delay. The first stable mapped person is selected automatically, unless you have manually selected a filter.

Once someone is selected, a different stable person never silently replaces them. A theme-matched bottom snackbar inside the task board asks **“Switch to Mo’s tasks?”** with **Yes**. Only tapping Yes switches; after **5 seconds**, it dismisses without changing the filter. This confirmation applies even more than 10 seconds after the previous switch. The SDK does not expose Kiosk's stock recognition snackbar, so this is a plugin-owned native prompt.

Repeated events do not extend or repeat a prompt. A person must stop being primary for at least 3 seconds and return before another prompt is allowed. Candidate changes, unknown/unmapped recognition, closing the board, or a manual filter tap dismiss the prompt; an expired/stale Yes cannot switch users. A closed board never opens itself or silently switches between users.

Unknown/unmapped people never select a user. If recognition clears, becomes unmapped, or is disabled, an automatic selection returns to All after the configured departure delay. Recognizing a mapped person during that delay cancels the reset. Kiosk itself may take a few seconds to clear recognition. Tapping a user, Unassigned or All overrides automatic selection and cancels any pending prompt; manual selections do not time out, and another recognized person still needs Yes to replace them.

Turning the toggle off restores ordinary manual filtering and resets to All. No recognition subscription is used while off. The manifest still declares `host.read` and `face.recognition` so Kiosk can show the permissions before installation; this requires a newer Kiosk version even if the feature is off. The plugin reads identity events only: it never starts the camera, receives face images, or stores biometric data. Recognized identities are not sent to Donetick. This is display personalization, not authentication; All and manual user filters remain accessible.

## API and security

The plugin performs read-only GETs against:

```text
/eapi/v1/circle/members
/eapi/v1/chore
```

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

Tests cover parsing, filtering, due-date ordering, RFC3339/timezones, empty/malformed payloads, URL validation, real parallel local HTTP requests, authentication, errors, response limits, cancellation, token isolation for external avatars, cache round-trips/account isolation/corruption/size limits and user-picker labels. Tests download a SHA-256-pinned `org.json` JAR from Maven Central to substitute for Android's runtime JSON implementation. For offline tests, set `JSON_JAR` to an existing `json-20240303.jar` (the same checksum is verified). The test JAR is never shipped.

### Device smoke test

The JVM tests do not render Android views. Before publishing, install the ZIP on a kiosk and verify:

- A real account loads members/photos and chores, with correct owner filtering.
- Restart online/offline: cached tasks appear with their original update time before refresh completes. Changing server/token never displays another account's tasks or names.
- Large task lists scroll smoothly; photo completion does not reset the task list's scroll position. Compare cold-start and cached-start load times on the device.
- Mapping picker shows display names with IDs, preserves existing numeric mappings, and Refresh updates choices on the kiosk and in Remote Admin.
- All, a single user and Unassigned; a user with no tasks; a circle with no chores.
- Overdue, today, tomorrow and undated rows in the kiosk timezone.
- Light/dark mode, Scale UI, narrow/landscape screens and long names.
- Failed token, Plus/scopes denial, offline refresh and recovery.
- Close, Back, show command, screensaver, disabling and changing settings during a fetch.
- Show while the screensaver is active (including with the board already open underneath): screensaver dismisses and the board appears. Map Toggle to a gesture: first gesture opens a closed board and dismisses the screensaver; next gesture closes it. Back/Close followed by Toggle opens it again. Verify normal idle screensaver activation still works.
- Face filtering off; first stable mapped recognition after 3 seconds; a passerby for less than 3 seconds; alternating primary people; another stable person both within and after 10 seconds of the previous switch.
- Bottom prompt in light/dark themes and narrow screens: Yes switches, 5-second expiry does not, repeated recognition does not extend/repeat it, and a brief recognition flicker does not re-arm it. Verify a person leaving primary recognition for at least 3 seconds and returning can prompt again.
- Candidate changes or departure during a prompt; stale/late Yes; manual user/All/Unassigned selection; departure reset and recovery; closing/reopening, disabling or changing settings while a dwell/prompt/reset is pending. Face-event delivery and Android timer/view integration require this device check.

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
