# YidScreen

Shows what this phone plays on a [YidScreen](https://gitlab.com/TripleU613/yidscreen) home dashboard, and lets the
dashboard control it. YidScreen is a self-hosted home hub written by someone else; every household runs its own, so
its address is whatever the user enters. Settings → YidScreen (route `settings/yidscreen`).

## How it works

1. **Pairing.** The dashboard shows an 8-digit code. The user enters it with the hub's address (or opens a
   `zemer://pair?url=…&code=…` link, which only fills the form in). `POST pair` returns a token for this phone.
2. **Listening.** While the playback service lives, the phone keeps one `GET commands?wait=25` open. The hub answers
   when a button is pressed, or after the wait. The phone only ever calls out; it opens no port.
3. **Reporting.** `POST state` on every change, at most once a second, and `POST cover` once per song.

All paths are under `<address>/zemer/v1/`. A hub removes a phone by answering `401 {"error":"revoked"}`.

## Code map (`yidscreen/`)

| File | Responsibility |
| --- | --- |
| `YidScreenPairing.kt` | The stored pairing, and the pure address / code / link rules (`YidScreenAddress`). |
| `YidScreenProtocol.kt` | Wire models and the pure decisions: `classify`, `batch`, `allowed`, `needsSending`, `retryDelayMs`. |
| `YidScreenClient.kt` | The HTTP calls. |
| `YidScreenSession.kt` | One connection: the listen and report loops, over the `YidScreenPlayer` seam (JVM-tested). |
| `ServiceYidScreenPlayer.kt` | That seam over `MusicService`: the state snapshot, and running a command. |
| `YidScreenController.kt` | Runs a session while paired, allowed by the settings and on the right network. |
| `YidScreenLink.kt` | Process-wide pairing state and status; pair and unpair. |

UI: `ui/screens/settings/YidScreenSettings.kt`, `viewmodels/YidScreenViewModel.kt`. The pairing is encrypted under an
Android Keystore key by `utils/KeystoreFile.kt`, in `noBackupFilesDir`.

## Rules

- **The hub is not a Zemer server.** It gets a plain OkHttp client: no `withZemerHeaders()`, no redirects (one would
  carry the token elsewhere). https only.
- **Only `401 {"error":"revoked"}` ends a pairing.** Any other failure, a login page or a proxy's error included, is
  retried with backoff.
- **The address and token are never logged or reported** (`YidScreenPairing.toString`, the client's log line), and
  they are not in DataStore, whose settings are part of telemetry. A song's id in the API is made up on the phone; the
  video id is never sent.
- **Commands run through the seams every other control uses** (`sessionPlayer`, `resumePlayback`, `skipNext`,
  `skipPrevious`, `toggleLike`), so casting and stations behave the same. A command not in the last `can` list is
  refused, but still confirmed in `lastCommand`.
- **An answer older than 40 s starts nothing**, and its presses are used up. A phone that slept must not start music
  hours later. A press the hub repeats runs once.
- **A new `epoch` means the hub restarted:** everything is sent again. The held request is the one call OkHttp must
  not repeat by itself (`heldHttp`), or a restart goes unnoticed for the length of the hold.
- **The hub decides when to rest** (`sleepSeconds`, Shabbos and Yom Tov). The phone then sends nothing.
- **A pairing link never connects by itself**: any web page can open one.

## Casting to a YidScreen speaker

A YidScreen speaker is also an FCast receiver. Its dashboard's Next and Previous arrive as arrow keys:
[fcast/03](../fcast/03-discovery-and-connection.md).

## Tests

`YidScreenProtocolTest`, `YidScreenPairingTest`, and `YidScreenSessionTest`, which runs a whole session over real HTTP
against a small stand-in hub. `ServiceYidScreenPlayer` and `YidScreenController` need Android and have no unit test.
