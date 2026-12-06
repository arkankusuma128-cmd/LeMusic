# LeMusic UI update

Scope of this update:
- Refreshed the library screen with a restrained Qobuz-inspired editorial layout and warm copper accent.
- Added a 10-control equalizer panel with persistent slider settings, enable/disable, and reset-to-flat.
- Added subtle tab and cover transitions.
- Preserved the existing ExoPlayer playback, FLAC/WAV library, metadata parsing, and LRC lyric code paths.

## Equalizer compatibility note

The UI exposes ten frequency controls. The implementation connects to Android's native `Equalizer` audio effect and maps each control to the closest band exposed by the device. Some Android audio stacks expose fewer than ten independent bands, so on those devices several controls can affect the same native band. The available hardware bands depend on the device/audio effect implementation.

## Build

The repository's GitHub Actions workflow builds a debug APK with Gradle 8.7 and Java 17. Push the updated source to GitHub or run the existing workflow manually using `workflow_dispatch`.

The screenshots in `preview/` are static visual previews of the intended screens, not captures from a running Android emulator.
