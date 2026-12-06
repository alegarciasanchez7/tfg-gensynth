## What's new in 0.6.2

- **Outputs:** the new **OUTPUTS** panel lists the destinations of the project (a file, a RabbitMQ queue…), each with its connector and settings. Every flow sends to an output, and several flows, from one group or from several, can send to the same one to write one file or fill one queue together. Change the connector of an output and all its flows change at once. Projects saved before 0.6.2 open with one output per flow, so they keep writing their own files.
- **Live monitor:** the **Live** tab of an output shows every message sent to it as it happens, with its flow and result. The **Live** tab of the bottom panel (it replaces Preview) shows the last messages of one flow. The bottom panel now starts minimised.
- **New files on every run:** File Output names each file after its output, with the date and time it is created, straight in the session folder (no group sub-folder), so starting again never adds to an earlier file.
- **Groups in order:** **Settings → Simulation → Groups run: Sequential** sends the groups one after another on each tick, in the order you set with **Move up** / **Move down**. A **Start Delay** makes a group begin some ticks later.
- **Command line:** `output` shows or changes the folder where the simulations write their files.
- **Clearer errors:** when a project cannot start, the message names the variables, flows and groups instead of internal ids. Cloned groups and flows now use their own copies of the lists their variables read, and no longer duplicate GROUP or GLOBAL variables.
- **Closing with unsaved changes:** closing the window asks whether to save, discard or cancel.
- **macOS:** fixed the window not opening on macOS. The log of the window is now kept in `desktop.log` (see *Where GenSynth keeps its files* in the User Guide).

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
