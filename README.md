# Donetick Tasks for Kiosk Satellite

A read-only family task board for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite), backed by [Donetick](https://github.com/donetick/donetick).

## Task board

- Large, horizontally scrolling user chips with profile photos (initials as a fallback).
- Tap a user to show their tasks; **All** shows everyone. Unassigned tasks have their own filter when present.
- Task names, current owners and local due dates/times.
- Overdue first, then upcoming by due date; undated tasks last. Headings separate Overdue, Today, Upcoming and No due date.
- Kiosk Satellite's native colors, light/dark theme and Rubik typeface, with calendar-inspired tinted chips and agenda rows.
- Automatic refresh (60 seconds by default), manual refresh and last-known data during connection failures. A warning identifies stale data.
- No task modifications or completion actions.

## Requirements

- Kiosk Satellite **2026.11.14 or newer**, on a device with a screen; Android 7/API 24 or newer.
- A reachable Donetick server and an API token belonging to the circle you want to display.
- Where scoped tokens are supported, grant **`chores:read`** and **`circle:read`**.
- **Donetick's external circle-members endpoint currently requires Plus access.** This is enforced by Donetick, including its external API middleware. A 403 may mean missing Plus access, missing token scopes or the wrong token circle. Check your server's version/configuration.

Only chores visible to the token's owner are returned. A token does not bypass Donetick privacy rules. `assignedTo` determines the current owner; the rotation pool in `assignees` does not make a task appear under every possible assignee.

## Install and configure

1. Build locally (below), or obtain the ZIP from a published release.
2. On the kiosk or in Remote Admin, open **Plugin Manager → Developer Tools → Install from ZIP** and choose `dist/donetick-0.1.0.zip`.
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
ks://plugin/donetick/refresh
```

The board is a native, full-screen overlay. Close or Android Back dismisses it without disabling background refresh. It respects the host's screensaver/menu/lockdown layering. User selection lasts for the current plugin session and resets to All when configuration changes.

## API and security

The plugin performs read-only GETs against:

```text
/eapi/v1/circle/members
/eapi/v1/chore
```

Authentication uses Donetick's **`secretkey`** header. API redirects are not followed, so configure the final server URL. HTTPS is strongly recommended; explicitly configured HTTP servers send the token unencrypted. TLS certificates are validated normally; private/self-signed certificates must be trusted by the device.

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

Tests cover parsing, filtering, due-date ordering, RFC3339/timezones, empty/malformed payloads, URL validation, real local HTTP requests, authentication, errors, response limits, cancellation and token isolation for external avatars. Tests download a SHA-256-pinned `org.json` JAR from Maven Central to substitute for Android's runtime JSON implementation. For offline tests, set `JSON_JAR` to an existing `json-20240303.jar` (the same checksum is verified). The test JAR is never shipped.

### Device smoke test

The JVM tests do not render Android views. Before publishing, install the ZIP on a kiosk and verify:

- A real account loads members/photos and chores, with correct owner filtering.
- All, a single user and Unassigned; a user with no tasks; a circle with no chores.
- Overdue, today, tomorrow and undated rows in the kiosk timezone.
- Light/dark mode, Scale UI, narrow/landscape screens and long names.
- Failed token, Plus/scopes denial, offline refresh and recovery.
- Close, Back, show command, screensaver, disabling and changing settings during a fetch.

### Releases

Publish a stable GitHub release from a version tag such as `v0.1.0`. `.github/workflows/build.yml` tests and builds the tagged source and attaches the manifest, ZIP and SHA-256 file using `github.token`, as Kiosk Satellite requires. Do not manually upload release assets. The tag version overrides the source manifest's development version.

## Source and license

Apache-2.0. `sdk/` and the packaging/validation tools are from the Apache-2.0 [Kiosk Satellite Community SDK](https://github.com/jxlarrea/kiosk-satellite-plugins). The board is independently implemented using native Android views and the public SDK, not copied Flutter calendar code.
