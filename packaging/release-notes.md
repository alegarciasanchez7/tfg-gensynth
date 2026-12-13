## What's new in 0.7.0

- **Record a run:** turn on **REC** before **START** to save every message in a `.gsrec` file: its order, time, flow, output, result, exact text and the value of each variable. Choose the file and which results to record (sent, failed, dropped). Passwords are never saved.
- **Pause:** the new button next to **STOP** pauses the simulation and resumes it where it left off, with the same output files, tick count and recording.
- **Replay mode:** open a recording with **Replay**, **Load**, a double click or **Open in replay**. The timeline and the feed show every message, with filters, search and its detail. The project stays loaded behind it.
- **RERUN:** send the messages again, exactly as they were, to copies of the recorded outputs: at the original pace (×1 to ×1000), as fast as possible or at a fixed rate, for a range of messages, once, N times or until stopped. Change an output before sending, for example another queue. A File Output replay writes the same file, byte for byte.
- **Analysis:** charts of the messages per second of each flow, a variable over time, the distribution of its values and the routes of point variables on the map.
- **Command line:** `start <file> --record` records a run, `see <file.gsrec>` shows what it holds and `replay <file.gsrec>` sends it again with the same choices as RERUN (`--speed`, `--rate`, `--from`, `--to`, `--repeat`, `--send`, `--flows` and `--set` for an output's settings), with `replay pause`, `resume` and `stop`, in both editions.

See the [User Guide](https://github.com/alegarciasanchez7/tfg-gensynth/blob/main/USER_GUIDE.md) for details.

## Download

| Your system | Application | CLI edition (no window) |
|---|---|---|
| Windows 10/11 (64-bit) | `GenSynth-installer-<version>.msi` | `GenSynth-cli-installer-<version>.msi` |
| Ubuntu, Debian, Linux Mint… | `GenSynth-installer-<version>.deb` | `GenSynth-cli-installer-<version>.deb` |
| Fedora, openSUSE, RHEL… | `GenSynth-installer-<version>.rpm` | `GenSynth-cli-installer-<version>.rpm` |
| macOS (Apple Silicon) | `GenSynth-installer-<version>.dmg` | `GenSynth-cli-installer-<version>.pkg` |

Java is included. `SHA256SUMS.txt` lists the checksum of every file.

> [!IMPORTANT]
> - **Windows:** GenSynth is not signed: in *"Windows protected your PC"*, click **More info → Run anyway**.
> - **macOS:** GenSynth is not signed: the first time, go to *System Settings → Privacy & Security* and click **Open Anyway** (for the app or the CLI `.pkg`).
> - **First start:** the application downloads its embedded browser once (about 150 MB), so it needs an internet connection.
