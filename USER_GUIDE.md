# GenSynth User Guide

GenSynth is a desktop application that generates synthetic event streams. You describe the devices
you want to simulate (sensors, machines, vehicles…), the values each one reports and how often it
reports them, and GenSynth produces the messages continuously, following a single simulation clock.

Messages are organised in **groups** and **flows**. Their content comes from configurable
**variables** (numbers, texts, lists, booleans, dates and positions), which can follow random,
scripted, periodic or correlated patterns. Each flow delivers its messages to a destination through
a **connector**: GenSynth writes to files out of the box, and connector plugins add other
technologies. Use it whenever you need realistic, repeatable data to develop, test or demonstrate a
system that consumes events.

This guide covers GenSynth **0.6.0**. For a quick overview, see the [README](README.md).

## Contents

1. [Installation](#installation)
2. [Key ideas](#key-ideas)
3. [The workspace](#the-workspace)
4. [Your first simulation](#your-first-simulation)
5. [Groups](#groups)
6. [Flows](#flows)
7. [Connectors](#connectors)
   - [Outputs](#outputs) · [File Output](#file-output-built-in) ·
     [Live monitor](#live-monitor) · [RabbitMQ](#rabbitmq-connector-built-in)
8. [Simulation clock and settings](#simulation-clock-and-settings)
   - [Ticks](#ticks) · [Pausing the simulation](#pausing-the-simulation) · [Settings](#settings)
9. [Variables](#variables)
   - [Creating a variable](#creating-a-variable) · [Scopes](#scopes) ·
     [The variable editor](#the-variable-editor)
     ([Inherit from a list](#inherit-value-from-parent-scope-list) ·
     [Conditional rules](#conditional-rules))
   - **[Numeric](#numeric-variables)**: [Random](#random) · [Constant](#constant) ·
     [Sequential](#sequential) · [Distribution](#distribution) · [Formula](#formula) ·
     [Sinusoidal Wave](#sinusoidal-wave) · [Linear Drift](#linear-drift) ·
     [Noise and spikes](#noise-and-spikes)
   - **[String](#string-variables)**: [modes](#string-modes) · [masks](#string-masks) ·
     [data corruption](#string-data-corruption)
   - **[List](#list-variables)**: [strategies](#list-selection-strategies) ·
     [Markov chain](#list-markov-chain)
   - **[Boolean](#boolean-variables)**: [patterns](#boolean-patterns)
   - **[Temporal](#temporal-variables)**: [advance mode](#temporal-advance-mode) ·
     [clock drift](#temporal-clock-drift) · [output format](#temporal-output-format)
   - **[Point](#point-variables)**: [visual editor](#point-visual-editor) ·
     [movement patterns](#point-movement-patterns) · [waypoint editor](#point-waypoint-editor) ·
     [graph route](#point-graph-route) · [spatial boundaries](#point-spatial-boundaries) ·
     [changing the coordinate system](#changing-the-coordinate-system)
10. [Recipes for typical event patterns](#recipes-for-typical-event-patterns)
11. [Saving and loading](#saving-and-loading)
12. [Record and replay](#record-and-replay)
   - [Recording a run](#recording-a-run) · [Opening a recording](#opening-a-recording) ·
     [RERUN](#sending-it-again-rerun) · [Analysis](#analysis) ·
     [Command line](#recording-and-replaying-from-the-command-line)
13. [Command line](#command-line)
14. [Feedback](#feedback)
15. [Keyboard shortcuts](#keyboard-shortcuts)
16. [Limitations](#limitations)
17. [Troubleshooting](#troubleshooting)

---

## Installation

Download the installer for your system from the
[**latest release**](https://github.com/alegarciasanchez7/tfg-gensynth/releases/latest).
Everything GenSynth needs is included: you do not need to install Java.

| Your system | File | How to install |
|---|---|---|
| Windows 10/11 (64-bit) | `GenSynth-installer-<version>.msi` | Double-click it and follow the steps; leave **Open GenSynth** checked on the last page to start it. GenSynth appears in the Start menu. |
| Ubuntu, Debian, Linux Mint… | `GenSynth-installer-<version>.deb` | Double-click it, or `sudo apt install ./GenSynth-installer-<version>.deb` |
| Fedora, openSUSE, RHEL… | `GenSynth-installer-<version>.rpm` | `sudo dnf install ./GenSynth-installer-<version>.rpm` |
| macOS (Apple Silicon) | `GenSynth-installer-<version>.dmg` | Open it and drag GenSynth into *Applications*. |

> **Important:**
>
> - **Windows:** GenSynth is not signed, so SmartScreen may show *"Windows protected your PC"*.
>   Click **More info → Run anyway**.
> - **macOS:** GenSynth is not signed by Apple, so the first time macOS does not open it. Click
>   **Done**, go to *System Settings → Privacy & Security*, click **Open Anyway** next to
>   *"GenSynth" was blocked* and confirm with your password; then **Open Anyway** again. Only once.
>   (Up to macOS 14, right-click GenSynth in *Applications* → **Open** also works; macOS 15 no
>   longer allows it.) The disk image includes a `READ_ME_FIRST.txt` file with these steps.
> - **First start:** GenSynth downloads its embedded browser (about 150 MB), so it needs an
>   internet connection. A window shows the progress; it only happens once.

### Updating

From version 0.5.2, GenSynth checks for new versions when it starts (it needs internet; offline,
nothing happens). When there is one, a notice shows what is new and lets **you** choose:

- **Update now**: GenSynth asks for confirmation (save your project first), downloads the installer
  of your system, checks that it is complete and has not been modified (SHA-256), and installs it.
  The download can be cancelled.
  - **Windows**: GenSynth closes and the new version installs with only a progress bar, in the
    same folder as before; Windows asks for permission as in the first installation. GenSynth
    opens again when it finishes. (From 0.6.0, the update still opens the installer wizard:
    check the installation folder if you changed it, and leave **Open GenSynth** checked at the end.)
  - **Linux** (`.deb` / `.rpm`): enter your password when asked; GenSynth restarts by itself.
    On Fedora or openSUSE, updating from 0.6.0 or earlier can remove GenSynth from the
    applications menu, although it stays installed: see [Troubleshooting](#troubleshooting).
  - **macOS**: GenSynth closes and the disk image opens: drag GenSynth to *Applications* again.
- **Not now**: keep working with the version you have; GenSynth asks again the next time it
  starts. A small **Update available** button stays next to the version in the top bar.
- **Skip this version**: GenSynth does not offer that version again (only a newer one).

Nothing is downloaded or installed unless you choose **Update now**. You can also check at any
time, or turn the check off, in **Settings → About & Updates**. Updating keeps your plugins,
settings and projects. To update by hand, install the new version over the old one.

Versions before 0.5.2 do not have this feature: install 0.5.2 by hand once.

### Where GenSynth keeps its files

| What | Installed application | Built from source |
|---|---|---|
| Plugins, autosave, embedded browser and downloaded updates | Windows: `%LOCALAPPDATA%\GenSynth`<br>Linux: `~/.local/share/gensynth`<br>macOS: `~/Library/Application Support/GenSynth` | `core/` |
| Generated files (`OUTPUT_FILES_<date>`), recordings (`recordings`) and replayed files (`REPLAY_FILES_<date>`) | `~/GenSynth` in your user folder (on Windows, `C:\Users\<you>\GenSynth`) | `core/` |
| Logs (`desktop.log` for the window, `cli.log` for the command line) | `logs` inside the data folder (first row) | `core/logs` |

You can choose another folder for the generated files in **Settings → Save & Storage → Output
folder** (see [Settings](#settings)). Uninstalling GenSynth does not delete these folders.

`desktop.log` holds the log of the last time the window was open, and `desktop.previous.log` the
one of the time before. Attach them when you report a problem.

### Connectors included

GenSynth includes two connectors, ready to use after installing: **File Output** and **RabbitMQ**
(see [Connectors](#connectors)). Other technologies are added with a connector plugin (see
[Importing a plugin](#importing-a-plugin)).

---

## Key ideas

| Concept | What it is |
|---|---|
| **Group** | A set of flows that start and stop together and share an output mode (parallel or sequential). Think of it as a site or a fleet. |
| **Flow** | One stream of messages: a message format (template), a pace (*Every N ticks*) and the output it sends to. Think of it as one device. |
| **Output** | Where flows send their messages: a connector with its settings (a file, a RabbitMQ queue…). Every flow sends to one; several flows can send to the same output. |
| **Variable** | A value generator (number, text, list item, boolean, date/time or position) that you insert in a template with `{{name}}`. |
| **Template** | The text of each message (JSON, XML, CSV or plain text) with `{{…}}` placeholders. |
| **Connector** | The kind of destination of an output: a file, RabbitMQ, or another one added with a plugin. |
| **Tick** | The global clock of the simulation. On every tick, each flow that is due generates one message. |

---

## The workspace

![Workspace overview](docs-assets/user-guide/01-workspace-overview.png)

| Area | What you find there |
|---|---|
| **Top bar** | Project name (a `*` means unsaved changes), status (**RUNNING** / **PAUSED** / **STOPPED**), **START** / **STOP**, the pause button ([pause the run](#pausing-the-simulation)), **REC** ([record the run](#recording-a-run)), **New**, **Load**, **Replay** ([open a recording](#opening-a-recording)), **Save**, **Save as**, **Connectors (N)** (catalog), **+** (import a plugin), **Feedback**, the version (on screens 1536 pixels wide or more; it is also in **Settings**) and the ⚙ **Settings** button. |
| **Resource bar** | Live metrics, see below. |
| **Left panel – GROUPS & FLOWS** | Your groups and the flows inside them. **+ ADD** opens a menu with **Add Group** and **Add Flow**. Each flow shows its live **msg/s**, **sent** (messages delivered), **fails** (messages that could not be generated or sent) and, when above 0, **dropped** in amber (messages lost on purpose by [event loss](#event-loss)), plus chips with the variables its template uses. A locked group shows a lock icon. The footer shows how many groups are running (locked groups never count) and how many are locked. Below the groups, **OUTPUTS** lists every [output](#outputs) of the project. |
| **Center** | The editor of the selected group, flow, output or variable, with a breadcrumb at the top. |
| **Right panel – VARIABLES** | The variables, split in **LOCAL**, **GROUP** and **GLOBAL** tabs. **+ ADD** creates a variable; the **→** button on a variable inserts it in the template you are editing. |
| **Bottom panel** | **Logs**, **Statistics** and **Live** (the last messages of a flow). It starts minimised: click one of its tabs, or the arrow at its right, to open it, and the arrow again to minimise it. |

Both side panels can be collapsed and resized by dragging their inner edge.

![Resource bar](docs-assets/user-guide/36-resource-bar.png)

The **resource bar** shows **CPU** and **RAM** used by GenSynth. The CPU bar is the share of the
whole computer (all cores); the RAM bar is the memory in use out of the most GenSynth may use
(by default a quarter of the computer's RAM, e.g. about 2 GB with 8 GB). It also shows **NET↑** /
**NET↓** (bytes per second sent and received), **MSG/S** (messages per second, with the total in brackets),
**TICK** (ticks per second, with the total number of ticks) and **UPTIME** of the current run.

---

## Your first simulation

This walkthrough builds three weather stations that send a JSON reading every second to a file.
It takes about five minutes.

![Add menu](docs-assets/user-guide/02-add-menu.png)

1. **Create a group.** In the left panel click **+ ADD → Add Group**, type the name
   `Weather network` and click **Create group**.

   ![Create group dialog](docs-assets/user-guide/03-create-group-dialog.png)

2. **Add a flow.** Click **+ add flow** under the group (or **+ ADD → Add Flow**). Name it
   `Station 1` and keep **Every N ticks** = `1`. As the project has no outputs yet, **Output** is
   **+ New output** with the connector **File Output**: type `weather` as **Output name** (when
   empty, the output takes the name of the flow) and click **Create flow**. The output appears
   under **OUTPUTS** in the left panel.

   ![Create flow dialog](docs-assets/user-guide/05-create-flow-dialog.png)

3. **Create the variables of the station.** In the right panel, select the **LOCAL** tab, click
   **+ ADD** and pick the type in the menu that opens (for example **Numeric**). In the dialog,
   type the name, set **Target Flow Assignment** to *Station 1* and click **Create Variable**: the
   editor of the new variable opens in the centre, ready to configure (to come back to it later,
   click the variable in the right panel). Create:

   | Name | Type | Configuration (Visual Editor) |
   |---|---|---|
   | `temperature` | Numeric | **Minimum** 15, **Maximum** 30, **Decimal Places** 1, pattern **Random** |
   | `humidity` | Numeric | **Minimum** 40, **Maximum** 80, pattern **Distribution → Normal / Gaussian** |
   | `condition` | List | Strategy **Weighted Random**, literal items `Sunny` (weight 5), `Cloudy` (3), `Rain` (1) |
   | `readingTime` | Temporal | **Advance Mode** = **Simulated Step**, **Start Date (ISO)** `2026-01-01T00:00:00Z`, **Step Duration (ms)** `60000`, **Format Preset** `UNIX_TIMESTAMP` |

4. **Write the message format.** Select *Station 1* in the left panel and write this in
   **Message Format** (you can also paste it as is):

   ```json
   {
     "station": "{{flow.name}}",
     "time": {{local.readingTime}},
     "temperature": {{local.temperature}},
     "humidity": {{local.humidity}},
     "condition": "{{local.condition}}"
   }
   ```

   To insert a variable without typing its name, type `{{`: a list of your variables opens under
   the cursor. Keep typing to filter it (`temp`), move with the arrow keys and press `Enter` (or
   `Tab`, or click). GenSynth writes the whole placeholder, closing braces included, with the
   scope in front (`local.`): `{{local.temperature}}` and `{{temperature}}` give the same value
   here (see [Scopes](#scopes)). Pick the entry without a dot: `readingTime.hour` and the like are
   [sub-properties](#writing-the-template). The ↗ button of a variable in the right panel inserts
   it at the cursor too.

   `{{flow.name}}` is replaced by the name of the flow, so every station sends its own ID.
   Text values go between quotes; numbers and booleans do not.

5. **Clone the station.** In the left panel open the **⋮** menu of *Station 1* (or the clone
   icon) and choose **Clone flow**. Set **Number of clones** = `2` and **Naming Pattern** =
   `Station ${index+1}`. The live preview shows *Station 2* and *Station 3*. Each clone gets a copy
   of the template and the LOCAL variables, so each station has its own generators, and sends to
   the same output, `weather`.

   ![Clone dialog](docs-assets/user-guide/09-clone-dialog.png)

6. **Start.** Click **START** in the top bar. The flows show `1.0 msg/s` and the **sent** counter
   grows.

7. **Watch the data.** Click the output `weather` under **OUTPUTS** and open its **Live** tab to
   see what the three stations send, as it happens (see [Live monitor](#live-monitor)). The bottom
   panel, minimised at first, has the **Live** tab of one flow and the **Logs** of every flow
   (filter with **only data**): click a tab to open it.

8. **Stop and find the file.** Click **STOP**. The messages of the three stations are in one
   file, `~/GenSynth/OUTPUT_FILES_<date>/weather_<date>.json` (a JSON array because the message
   format is JSON); on Windows, `~` is your user folder, `C:\Users\<you>`. To get one file per
   station, give each station an output of its own (see [Outputs](#outputs)). The **Session folder** line at the top of
   **Logs** shows the exact folder from the moment you click START, and keeps it after STOP:
   **Copy** copies the path and **Open** shows the folder in your file explorer. To write the
   files somewhere else, change **Settings → Save & Storage → Output folder**.

9. **Save the project.** Click **Save as** and choose a name such as `weather.gsynth`, in a folder
   of yours such as *Documents*. Not in the folder where GenSynth is installed
   (`C:\Program Files\GenSynth` on Windows): it is read-only, and GenSynth asks for another
   folder.

### Sending to RabbitMQ

1. **Run a broker.** The quickest way is Docker:

   ```bash
   docker run -d --name rabbitmq -p 5672:5672 -p 15672:15672 rabbitmq:3-management
   ```

2. **Point the output to RabbitMQ.** The RabbitMQ connector is included in GenSynth: there is
   nothing to install. Click the output `weather` under **OUTPUTS** in the left panel (or
   **Edit output ›** in a station) and change its **Connector** to **RabbitMQ**: the three stations
   send to it, so they all change at once. The form asks for the broker (**Host**, **Port**, **Username**, **Password**) and the **Queue** the
   messages go to. For a local broker the defaults (`localhost`, `5672`, `guest`, `guest`) already
   work, so only one field needs a value:

   | Field | Value |
   |---|---|
   | **Queue** | `weather-readings` |

   GenSynth creates the queue (durable) if it does not exist and sends every message straight to
   it, so messages are kept until your consumer reads them. To send through an exchange instead,
   open **Advanced options** (see [RabbitMQ connector](#rabbitmq-connector-built-in)).
3. **Start** and open the management UI at <http://localhost:15672> (user `guest`, password
   `guest`). In **Queues → weather-readings → Get messages** you can see the JSON of each reading.

All the RabbitMQ fields are described in [RabbitMQ connector](#rabbitmq-connector-built-in).

### Consuming the events

- Each JSON key of your template becomes a property of the event in your CEP engine: declare
  the event type (schema) with the same names and types. Keep the types stable: numbers without
  quotes, text between quotes.
- `{{flow.name}}` (or any LOCAL variable) identifies the device, so you can group or partition
  by it.
- For **event time**, do not use `{{ts}}` (the computer's clock). Use a Temporal variable in
  **Simulated Step** mode with the **UNIX_TIMESTAMP** format: it produces epoch milliseconds that
  advance by exactly the step you choose, independently of how fast GenSynth runs. Feed that field
  to the engine as the event timestamp (in Esper, for example, by driving its external clock with
  it). See [Simulated event time](#simulated-event-time).
- RabbitMQ messages are persistent and carry the header `content-type: application/json`.

---

## Groups

A group gathers flows that are started and stopped together. Create one with **+ ADD → Add
Group**: the dialog asks for a **Name** and an optional **Description**.

Click a group to open its workspace:

![Group workspace](docs-assets/user-guide/04-group-workspace.png)

| Element | What it does |
|---|---|
| Status badge | **RUNNING**, **STOPPED** or **PAUSED**. |
| **THROUGHPUT** / **FLOWS** / **ERRORS** | Messages per second of the whole group, number of flows, and flows currently in error. |
| **Group Name** | Name of the group. |
| **Output Mode** | **Parallel** (default) or **Sequential**, see below. Applies the next time the group starts. |
| **Sequential Order** | Only for sequential groups: **Flow order**, **Random** or **First generated**, see below. Applies the next time the group starts. |
| **Start Delay (ticks)** | Ticks the group waits after **START** before sending its first messages: with 5, a group started on tick 1 sends for the first time on tick 6, and its *Every N ticks* and event loss count from that tick. 0 (default) sends on the first tick. It is waited when the group starts, not when it resumes after **PAUSE**. Applies the next time the group starts. |
| **Description** | Free text for your own notes. |
| **Flows in this group** | Click a flow to open it. The number on the left is its position; the ↑ / ↓ arrows move it. The order is also the order of the flows in the left panel and, with **Flow order**, the order in which a sequential group sends. It applies at once, even while the group runs. |
| **Discard** / **Delete** | Revert the unsaved changes of the group / delete it with all its flows. |

### Output modes

| Mode | Behaviour | When to use it |
|---|---|---|
| **Parallel** | Each flow has its own sender thread and sends as soon as it generates its message. If a flow is still sending when its next tick arrives, that tick is skipped for that flow (the log warns *"Sending is slower than the tick rate"*). | Independent devices; maximum throughput. |
| **Sequential** | The messages of all flows go into one queue and a single sender publishes them one after another, in tick order and, inside a tick, in the group's **Sequential Order**. If the queue (10 000 messages) is full, the whole tick is skipped for the group. | When the arrival order at the broker matters, e.g. to test rules that depend on event order across devices. |

**Sequential Order** decides the order of the messages of the same tick:

| Order | Messages of a tick are sent… | Use it to test… |
|---|---|---|
| **Flow order** (default) | In the order of the flow list, which you set with the ↑ / ↓ arrows. Always the same order. | A fixed, reproducible sequence (e.g. sensor A always before sensor B). |
| **Random** | In a new random order on every tick. | Rules that must not depend on which device reports first. |
| **First generated** | As soon as each one is ready: the flows generate at the same time and the fastest one is sent first. A flow still generating when its next tick arrives skips that tick. | Arrival order driven by generation time, like real devices. `{{n}}` may then arrive out of order. |

### How the groups run together

**Settings → Simulation → Groups run** decides how the groups relate to each other on each tick
(saved with the project, applied at once, even while the simulation runs):

| Groups run | Behaviour |
|---|---|
| **Parallel** (default) | Every group sends on its own, without waiting for the others, as before 0.6.2. |
| **Sequential** | On each tick the groups send one after another, in the order of the group list: a group starts the messages of a tick only once every message of the group above it for that tick has been sent (or dropped by event loss, or failed). Inside each group its **Output Mode** still applies: a Parallel group sends its flows at once, a Sequential one in its **Sequential Order**. |

Change the order of the groups with **Move up** / **Move down** in the [group menu](#group-menu-)
(it is saved with the project). With **Groups run: Sequential**, a slow group delays the groups
below it: if more than 16 ticks are waiting, the next tick is skipped for every flow (the log
warns, as with a slow flow). Combine it with the **Start Delay** of each group to make one group
begin some ticks after another, for example a group of alarms that starts 10 ticks after the
sensors.

### Group menu (⋮)

| Action | What it does |
|---|---|
| **Lock group** / **Unlock group** | Lock disables every flow of the group: while the simulation runs, they stop generating messages, and the group workspace shows a **LOCKED** badge instead of its run status. A group locked when you click **START** does not open its connectors, so it creates no output file. Unlock enables the flows again, even while the simulation runs. Useful to silence a site without deleting it. |
| **Clone group** | Creates copies of the group with all its flows (same flow names and settings, event loss included), their LOCAL variables and the GROUP variables. The group names follow a [naming pattern](#naming-patterns). |
| **Repeater** | Creates several new flows at once in this group, see below. |
| **Move up** / **Move down** | Changes the position of the group in the list, which is the order in which the groups send when **Groups run** is **Sequential** (see [How the groups run together](#how-the-groups-run-together)). Applies at once. |
| **Delete group** | Deletes the group and its flows (also available with right-click). |

### Repeater

<img src="docs-assets/user-guide/06-create-flow-repeater.png" alt="Repeater" width="320">

The Repeater is the **Add flow** dialog with a quantity: it creates **Number of flows** flows
named with a **Naming Pattern** from a **Base name**, all with the same **Every N ticks** and the
same **Output** (with **+ New output**, one output is created for all of them, named after the
**Base name** unless you type another **Output name**). The new flows start with an empty template
(`{}`) and no variables.

> **Tip:** to create many identical devices, it is usually faster to configure one flow
> completely (template, LOCAL variables) and then use **Clone flow**, which copies everything.

### Naming patterns

Clone and Repeater name the new items with a pattern:

| Token | Replaced by | Example (base name `Station 1`, 3 copies) |
|---|---|---|
| `${name}` | The original or base name | `${name} copy` → *Station 1 copy*, *Station 1 copy (2)*, *Station 1 copy (3)* |
| `${index}` | The position of the copy: 1, 2, 3… | `Station ${index}` → *Station 1, Station 2, Station 3* |
| `${index+K}` / `${index-K}` | The position shifted by K | `Station ${index+1}` → *Station 2, Station 3, Station 4* |

The default clone pattern is `${name} (Clone ${index})`; the Repeater default is
`${name} ${index}`. Click **+ ${name}** / **+ ${index}** to append a token, and check the
**Live Preview** before confirming. You can create 1 to 50 copies at a time.

Names must be unique: two flows of the same group, or two groups, cannot share a name (spaces at
the ends and upper/lower case are ignored). When a generated name is already taken, ` (2)`,
` (3)`… is added with the first free number, and the **Live Preview** shows the final names.

---

## Flows

### Creating a flow

Use **+ add flow** under a group, **+ ADD → Add Flow** or the Repeater.

| Field | What it does | Default / range |
|---|---|---|
| **Group** | Group of the flow (only shown when no group is selected). | — |
| **Name** | Name of the flow; available in templates as `{{flow.name}}`. It must be unique in its group (spaces at the ends and case are ignored): a duplicate is reported and the flow cannot be created. The same name can be used in another group. | Required |
| **Every N ticks** | The flow sends one message every N ticks of the global clock. | 1 (whole number ≥ 1) |
| **Output** | Where the flow sends its messages: one of the [outputs](#outputs) of the project, or **+ New output**, which creates one with the flow: its **Output name** (when empty, the name of the flow), its **Connector** and the connector fields. | The first output; **+ New output** with **File Output** when there is none |

With **+ New output**, the flow cannot be created until every required connector field (marked
with **\***) is valid and the output name is not used by another output.

### The flow workspace

![Flow workspace](docs-assets/user-guide/07-flow-workspace.png)

- **Header:** name, connection status (**CONNECTED**, **DISCONNECTED**, **ERROR**, **WARNING**),
  live msg/s, the last error message if any, **Discard** and **Delete**.
- **Technical Configuration:** **Flow Name**, **Every N ticks**, **OUTPUT** (the output the flow
  sends to and **Edit output ›**, which opens it; **+ New output…** in the list creates one
  without leaving the flow; see [Outputs](#outputs)) and the **EVENT LOSS** section (see [Event loss](#event-loss)). The connector
  and its fields belong to the output, so they are changed in the output.
- **Message Format:** the template editor, with the **JSON / XML / CSV / PLAIN** buttons. The
  format also sets the extension of the [File Output](#file-output-built-in) file.

In the left panel, the **⋮** menu of a flow offers **Lock flow** / **Unlock flow**, **Clone flow**
(copies the template, *Every N ticks*, the event loss and the LOCAL variables; the clone sends to
the same output) and **Delete flow** (its output stays, even if no other flow uses it). A locked
flow generates nothing and opens no connector; unlocking it while the simulation runs makes it
start sending.

Changes to the template, to *Every N ticks* and to the event loss of a running flow apply live.
Choosing another output, or changing the connector or the fields of an output, takes effect the
next time you click **START**.

### Writing the template

![Template editor](docs-assets/user-guide/08-template-editor.png)

The template is the exact text of each message. Every `{{…}}` placeholder is replaced when the
message is generated; everything else is copied as is.

- Type `{{` to open the autocomplete: it lists the built-ins, the variables the flow can reach
  and their sub-properties, filtered by what you type after `{{` (names that start with it come
  first). Use the arrow keys and **Enter** or **Tab** to insert.
- Placeholders are highlighted: green when valid, red when the variable does not exist or is not
  reachable from this flow.
- **Tab** outside the autocomplete inserts two spaces.

**Built-in placeholders**

| Placeholder | Value |
|---|---|
| `{{uuid}}` | A random UUID, new for every message. |
| `{{ts}}` | The computer's current time in ISO-8601, UTC (e.g. `2026-10-17T09:15:30.123Z`). |
| `{{n}}` | A message sequence number shared by all flows (unique across flows). It starts at 1 when GenSynth opens and keeps counting across STOP/START. |
| `{{flow.name}}` | The name of the flow that renders the template. |

**Referring to variables**

| Syntax | Meaning |
|---|---|
| `{{temperature}}` | The variable `temperature` reachable from this flow. If several share the name, the closest scope wins: LOCAL, then GROUP, then GLOBAL. |
| `{{local.temperature}}`, `{{group.temperature}}`, `{{global.temperature}}` | Force a scope. The autocomplete inserts this form. |
| `{{temperature.round}}`, `{{readingTime.hour}}`… | A sub-property of the value (see the table below). |

Rules worth remembering:

- **One value per variable per message.** If a variable appears twice in a template, or is used
  by a formula or a conditional rule of another variable, all of them see the same value in that
  message. The next message gets a new value.
- A placeholder whose variable cannot be found is left in the message unchanged (e.g.
  `{{tempreature}}`), which makes typos easy to spot in the Live tab.
- Values are inserted as plain text, without quotes. In JSON, put text, dates and list items
  between quotes (`"{{condition}}"`) and leave numbers, booleans and UNIX timestamps without them.

**How each type is written**

| Type | Inserted as |
|---|---|
| Numeric | The number (`23.4`, `17`). With prefix, suffix or padding it becomes text (`023 kg`) and needs quotes in JSON. |
| String | The text. |
| List | The selected item; with **Fixed Subset** a JSON array such as `["a", 2]`. |
| Boolean | `true` / `false`. |
| Temporal | The formatted date; with `UNIX_TIMESTAMP`, epoch milliseconds. |
| Point | A JSON object such as `{"x": 12.5, "y": 40.1}` (use sub-properties to get single coordinates). |

Points and **Fixed Subset** lists follow the format of the template:

- **JSON laid out on several lines** (one field per line): the object or array is written on
  several lines too, with the indentation of the template. A one-line template keeps it on one
  line.
- **XML**: as child elements, e.g. `<posicion>{{local.puntito}}</posicion>` gives
  `<posicion><x>12.5</x><y>40.1</y></posicion>` (list items as `<item>` elements), on several
  lines when the template is.
- **CSV**: in one quoted cell (`"{""x"": 12.5, ""y"": 40.1}"`), so its commas do not split the
  row. Use the sub-properties (`{{local.puntito.x}}`) for one column per coordinate.

The DATA logs and the Live tab show messages with their line breaks.

**Sub-properties by type** (names are case-insensitive)

| Type | Sub-properties |
|---|---|
| Numeric | `.integerPart` (`.int`), `.decimalPart` (`.fraction`), `.abs`, `.round`, `.floor`, `.ceil`, `.sign` |
| String | `.length` (`.size`), `.upper`, `.lower`, `.trim`, `.firstChar`, `.lastChar` |
| Boolean | `.inverse` (`.not`), `.asNumber` (`1`/`0`), `.asString`, `.upper` (`TRUE`/`FALSE`) |
| Temporal | `.year`, `.monthNumber`, `.monthText` (`January`), `.monthShort` (`Jan`), `.day`, `.dayOfWeek` (`Monday`), `.dayOfWeekNumber` (1–7), `.hour`, `.minute`, `.second`, `.timestamp` (epoch ms), `.timezone` |
| List | `.size`, `.first`, `.last` with every strategy: with **Fixed Subset** they describe the subset; with the strategies that pick one item, `.size` is 1 and `.first` / `.last` are that item. `.item0`, `.item1`… (0-based) only with **Fixed Subset**. |
| Point | `.x`, `.y`, `.z` (Cartesian); `.latitude`, `.longitude`, `.altitude`, `.altitudeUnit`, `.altitudeReference`, and `.latitudeDecimal` / `.longitudeDecimal` in DMS format (Geospatial); `.nodeName`, `.nodeId`, `.targetNodeName`, `.targetNodeId`, `.isPaused` (Graph Route) |

Temporal sub-properties use the instant the variable generated for this message, whatever its
output format, so `{{readingTime}}` and `{{readingTime.hour}}` always describe the same moment.
Hours, days and months are given in the variable's **Time Zone**, or in the computer's zone when
it is empty (the same zone used to format the value).

The autocomplete offers the List sub-properties only for **Fixed Subset** lists (a list without a
strategy counts as Weighted Random), and `.item0`, `.item1`… on any other list are highlighted in
red.

### Converting the format

The highlighted button is the format you chose for the template. It only changes by itself when
the text is a complete JSON document or XML, which are always sent as such. While you write, it
keeps your choice. Click **JSON**, **XML**, **CSV** or **PLAIN** above the editor to switch: the
template is converted at once, and a notice confirms it with **Undo** to go back.

Every format is converted from the template you had before clicking, not from the last
conversion, so going round the formats never changes the message: each format always gives the
same text, and the first format gives back exactly what you wrote. Once you edit the text, the
edited template is the new starting point. GenSynth remembers the starting point of each flow
until you close it.

- When the template is empty, already valid in the new format, or the new format still being
  written (such as `{"id": ` for JSON), only the format changes and the text stays the same.
- Otherwise the text is converted:
  - From JSON, placeholders may be quoted or not (`"t": {{temp}}`). JSON with nested objects or
    lists cannot become CSV: the notice says which field to flatten.
  - From CSV, the first line is the header; text without data rows is converted as plain text.
  - From XML, each child element becomes a field (repeated elements become a list). XML with
    attributes, comments or text mixed with elements is not converted, so nothing is lost.
  - Plain text becomes a single `message` field.
  - Converting CSV or XML to JSON writes the placeholders between quotes, so a number arrives as
    text; remove the quotes of numeric placeholders afterwards if needed.
- When the template cannot be converted (unfinished JSON or XML, content that would be lost),
  nothing changes and the notice says why. JSON or XML content is always sent as JSON or XML, so
  it cannot be set to **PLAIN**.

GenSynth sends exactly the text of the template. The format decides the kind of file
[File Output](#file-output-built-in) writes (`.json`, `.xml`, `.csv` or `.txt`) and how points
and lists are written in CSV.

### Event loss

![EVENT LOSS section of a flow](docs-assets/user-guide/41-flow-event-loss.png)

The **EVENT LOSS** section, after the connector fields of the **Technical Configuration** column,
makes a flow lose some of its messages on purpose, to test how your consumer copes with missing
events. Lost messages are generated but never sent, and they count as **dropped** (not as sent nor
as fails).

| Field | What it does | Default |
|---|---|---|
| **Random loss (%)** | Share of the generated messages lost at random (0–100, decimals allowed). | 0 (off) |
| **Outage every N ticks** | Length of the outage cycle, in ticks. | 0 (off) |
| **Outage length (ticks)** | The last ticks of each cycle lose every message. | 0 |

How outages work:

- Ticks are counted from the start of the group (tick 0), and the outage is the last *length*
  ticks of each cycle (at most the whole cycle). With **Outage every N ticks** `4` and **Outage
  length** `2`, the messages of ticks 2, 3, 6, 7, 10, 11… are lost.
- The cycle counts simulation ticks, not messages of the flow: with *Every N ticks* = 3, only the
  messages that fall on outage ticks are lost.
- Outside an outage, each message is lost with the **Random loss (%)** probability.
- When the length is equal to or greater than the cycle, an amber warning says that every message
  of the flow is lost.
- **START** restarts the cycle at tick 0; resuming after the pause button goes on with it.

Good to know:

- The fields are applied when you leave them or press `Enter`; a running flow uses them from the
  next tick. They mark the flow as unsaved (`*`), **Discard** reverts them and they are saved in
  the `.gsynth` file.
- **Clone flow** and **Clone group** copy them. The **Add flow** dialog does not show them: new
  flows start without loss.
- Lost messages still use `{{n}}` and advance the variables of the message, so a LOCAL counter
  shows gaps where messages were lost (see
  [Missing events](#missing-events-lost-messages-and-outages)).
- The **dropped** counter is kept on pause and on stop, and resets when the group starts again from
  stopped, like the other counters.

### Live messages, logs and statistics

The bottom panel starts minimised, showing only its tabs: click **Logs**, **Statistics** or
**Live** to open it on that tab, and the arrow at its right to minimise it again. Drag its top
edge to change its height.

![Logs](docs-assets/user-guide/32-bottom-logs.png)

- **Logs:** messages from GenSynth and from the flows. The **Session folder** line at the top shows
  where the files of the current (or last) session are written, with **Copy** and **Open**; no
  filter hides it. Filter by level (**ALL**, **INFO**,
  **WARN**, **ERROR**, **DEBUG**, **DATA**), by **Group** and by **Flow**; **only data** shows just
  the generated messages. The trash icon clears the list, and **Connector Health** at the top shows
  the state of each connector. To keep the interface fluid, each flow logs at most about four
  messages per second, cut to 250 characters; the destination still receives every message.

![Statistics](docs-assets/user-guide/33-bottom-statistics.png)

- **Statistics:** **TOTAL SENT** and **ERRORS** (kept after **STOP**, until GenSynth is closed;
  ERRORS also counts connector and command errors, so it can be higher than the sum of the flows'
  fails), **DROPPED** (messages of all flows lost on purpose by [event loss](#event-loss); 0 while
  not running), **ACTIVE FLOWS**, **AVG LATENCY** (time the connector takes to confirm a message)
  and the throughput by technology.

![Live](docs-assets/user-guide/34-bottom-live.png)

- **Live:** choose a **Flow** to see its **Template** next to the **last messages** it sent, newest
  first, each with its time and result (**sent**, **dropped** or **failed**, with the reason). It
  works the same for every connector, and the messages stay after the simulation stops. For a File
  Output it also shows the file, its size and an **Open file** button. **Pause** freezes the list
  to read it while new messages arrive (**Resume** catches up) and **Clear** empties it. It also
  shows *→ name* of the output of the flow and **Whole output ›**, which opens the monitor of the
  whole output, with the messages of all its flows (see [Live monitor](#live-monitor)).

**Counters:** a message is **sent** when the connector confirms it (for RabbitMQ, when the broker
acknowledges it); it is a **fail** when it cannot be generated (for example an invalid variable)
or the destination rejects it; it is **dropped** when it is generated but lost on purpose by
[event loss](#event-loss). The logs explain each failure. Every generated message is sent, a fail,
dropped or still pending: generated = sent + fails + dropped + pending.

---

## Connectors

The connector of an [output](#outputs) decides where the messages of its flows go. Each connector
shows its own fields; hover the **ⓘ** icon next to a field to see what it means. Fields marked with
**\*** are required, and an output cannot be created until they are filled in. Password fields
have an eye icon to show the value, and folder fields a **Browse** button.

A message only counts as **sent** when the connector confirms that it was delivered; otherwise it
counts as a **fail**.

### Outputs

An **output** is a destination (a file, a RabbitMQ queue…) with its connector and settings, set up
once in the project. Every flow sends to one output; when several flows, from one group or from
several, send to the same output, they share it: it is the way to collect the messages of many
flows in one file or one queue, and to change their destination in one place.

- **Create an output** in the left panel, under **OUTPUTS**, with **+** (or **+ add output**): give
  it a **Name**, choose a **Connector** and fill in its fields. Names are unique (case is ignored).
  You can also create one while creating a flow, with **Output → + New output**.
- **Choose the output of a flow** when you create it, or later in its **OUTPUT** field
  (**+ New output…** there creates one without leaving the flow).
- **START.** The flows of an output send through one connection: a File Output output writes one
  file and a RabbitMQ output uses one connection to the broker.

![Output](docs-assets/user-guide/60-shared-output.png)

**OUTPUTS** lists every output with its connector, its name (with `*` when it has unsaved changes),
a dot while it is sending and the number of flows that use it. Click an output to open it:
**Settings** has its name, connector and fields, and the flows that use it (click one to open it);
**Live** is its [live monitor](#live-monitor). In the groups tree, each flow shows *→ name* of its
output.

Good to know:

- A File Output output writes one file named after its **File name**, or after the output when
  empty, straight in the output directory: for example
  `~/GenSynth/OUTPUT_FILES_<date>/readings_2026-11-30_21-05-12.json`. It is opened once for all its
  flows and closed when the last one stops, so a JSON file is still one array and an XML file one
  `<dataset>`.
- The flows of a File Output output need the same **Message Format**: otherwise **START** refuses
  them with *The flows of output 'readings' use different Message Formats (A: JSON, B: CSV)*. The
  output and its flows show this warning before you start. A RabbitMQ queue takes messages of any
  format.
- **Clone flow**, **Clone group** and the Repeater keep the output: the new flows send to the same
  output as the original. To give a flow its own file or queue, choose another output in it.
- Deleting a flow keeps its output. An output that flows use cannot be deleted: **Delete** says
  which flows use it; point them to another output first.
- Changes to the output settings take effect on the next **START**.
- Outputs are saved in the project (and in exported projects); **Discard** works on them as on
  groups and flows.
- **Projects saved before 0.6.2** have no outputs: when you open one, each flow gets an output of
  its own with the connector and settings it had, named after the flow (or *Group - Flow* when
  that name is taken), so it keeps writing its own file or sending to its own queue. Files no
  longer go into a sub-folder of their group: when two of those outputs would write the same file,
  the second gets the **File name** *Group - file name*. Save the project to keep its outputs.
- Order of the lines: the flows of a **Parallel** group write in the order their messages are
  ready, so the lines of one tick may come in any order; a **Sequential** group writes them in its
  **Sequential Order**; with **Groups run: Sequential** the lines of one group come before those of
  the next one on each tick (see [How the groups run together](#how-the-groups-run-together)).

### File Output (built in)

GenSynth includes two connectors, always available: this one, which writes the messages of the
flows of an output to a file, and [RabbitMQ](#rabbitmq-connector-built-in).

| Field | What it does | Default |
|---|---|---|
| **Output directory** | Optional. When empty, files go to the folder of the current session, `OUTPUT_FILES_<date>/`, inside the **Output folder** of [Settings](#settings) (see [Where GenSynth keeps its files](#where-gensynth-keeps-its-files)). | Session folder |
| **File name** | Optional. When empty, the name of the output is used. The date and time the file is created and the extension are added automatically. | Output name |

The file follows the **Message Format** of its flows (the highlighted button above the editor):

| Message Format | File |
|---|---|
| **JSON** | `.json`: a JSON array with one message per entry |
| **XML** | `.xml`: an XML `<dataset>` with one message per entry |
| **CSV** | `.csv`: one message per line |
| **PLAIN** | `.txt`: one message per line |

For example, with PLAIN an output *Sensor 1* started on 30 November 2026 at 21:05:12 writes to
`~/GenSynth/OUTPUT_FILES_<date>/Sensor_1_2026-11-30_21-05-12.txt` (characters other than letters,
digits, `.`, `_` and `-` become `_`).

Good to know:

- Every run writes **new files**: the name carries the date and time the file was created, so
  starting again (a group, or the whole simulation) never adds to the file of an earlier run,
  even with a fixed **Output directory**. Two files created in the same second get `_2`, `_3`…
  Every **START** of the whole simulation also creates a new session folder.
- Two outputs cannot write to the same file at once (to write one file from several flows, make
  them send to the same output). Output names that turn into the same file name (*Sensor 1* and
  *Sensor_1*), or two outputs with the same **File name** in the same folder, make the flows of
  the second output fail to start with *File "…" is already used by another output*; give it a
  different name or **File name**.
- With JSON the `[` … `]` is closed when you click **STOP**.
- CSV writes each message as one line and adds no header: write the header yourself if your tool
  needs one. All the lines of a CSV file need the same number of columns: a message with other
  columns is not written and counts as a **fail** (*Message not written: it has 2 CSV columns, but
  the file … has 3*).
- The file format is set when the output starts: after changing the Message Format of a running
  flow, stop and start its group to write the new kind of file.

### Live monitor

![Live monitor](docs-assets/user-guide/61-live-monitor.png)

The **Live** tab of an output shows what GenSynth sends there, as it happens: one row per
message with its time, tick, flow, result (**sent**, **dropped** or **failed**, with the reason)
and the message, newest first. The top line shows **LIVE** with the messages per second (or
**PAUSED**) and the totals; with several flows you can filter by flow. **Pause**, **Resume** and
**Clear** work as in the [Live tab](#live-messages-logs-and-statistics) of the bottom panel, and
for a File Output the file, its size and **Open file** appear at the top (on a computer without a
graphical desktop GenSynth says where the file is instead).

The monitor shows what GenSynth sent, the same for every connector; it does not read anything
back from the file or the queue. It keeps the last 200 messages of each flow, and a message longer
than 2000 characters is cut.

### Connector catalog

![Connector catalog](docs-assets/user-guide/10-connector-catalog.png)

Click **Connectors (N)** in the top bar to open the catalog. For each loaded connector it shows:

- its name, version, description and health;
- **Usage:** how many running **Flows** use it and how many are **Connected**, have **Warnings**
  or **Errors**;
- **Configuration fields:** each field, whether it is **Required** or **Optional**, its
  **Default**, its **Range** and its **Options**, in the order a flow shows them;
- **Uninstall** (installed plugins only): removes the plugin and restarts GenSynth. Flows that
  used it will need another connector.

**Import plugin** is also available from the catalog.

### Importing a plugin

![Plugin import](docs-assets/user-guide/11-plugin-import.png)

Any destination other than a file or RabbitMQ is added with a **connector plugin**: a single `.jar` file that
teaches GenSynth to send messages to a technology such as a message broker (AMQP, MQTT, Kafka…),
a TCP/UDP socket or an HTTP endpoint. Plugins are distributed separately from GenSynth, and anyone
can implement one by following the [Plugin Developer Guide](plugin-api/PLUGIN_DEVELOPER_GUIDE.md).

1. Click **+** (Import Plugin) in the top bar, or **Import plugin** in the catalog.
2. Drop the `.jar` file on the panel, or click it to browse your disk. **Plugin Name** and
   **Version** are filled in from the file.
3. GenSynth validates the plugin; the **Validation Logs** show each check.
4. Click **Import Validated Plugin** and confirm with **INSTALL & RESTART**. GenSynth restarts
   (running flows stop) and the new connector appears in the connector list of every flow.

From a terminal, `plugins add <file.jar>` does the same (see [Command line](#command-line)): it
runs the same checks, asks for confirmation and installs the plugin in the same folder, so the
window and the command line share it.

### RabbitMQ connector (built in)

![RabbitMQ fields](docs-assets/user-guide/12-rabbitmq-fields.png)

The RabbitMQ connector is included in GenSynth (since 0.5.2; before, it was a separate plugin). By
default it sends each message straight to a queue, and waits for the broker's confirmation before
counting it as sent. Its source code is in [`connectors/rabbitmq`](connectors/rabbitmq), a complete
example of a connector plugin.

The form shows the essential fields first. The exchange settings are under **Advanced options**,
collapsed; the section opens by itself when one of its fields has a value of its own (for example a
project that sends to an exchange).

| Field | What it does | Default |
|---|---|---|
| **Host** \* | Host name or IP address of the broker. | `localhost` |
| **Port** | AMQP port of the broker (TLS is not supported). | `5672` (1–65535) |
| **Username** \* | Broker user. The default `guest` user can only connect from `localhost`. | `guest` |
| **Password** \* | Password of the user. | `guest` |
| **Queue** \* | Queue that receives the messages. It is created (durable) if it does not exist. | — |
| *Advanced options* | | |
| **Virtual host** | Virtual host to connect to. Use `/` unless your broker separates environments with vhosts. | `/` |
| **Exchange** | Optional. Exchange that receives the messages instead of the queue; it is created if it does not exist and the queue is bound to it. Empty: the messages go straight to the queue. | Empty |
| **Exchange type** | `topic` (routing key patterns with `*` and `#`), `direct` (exact routing key), `fanout` (every bound queue, key ignored) or `headers`. Only used with an exchange; must match the type of an existing exchange. | `topic` |
| **Durable exchange** | Declares the exchange as durable so it survives a broker restart. Only used with an exchange; must match an existing exchange. | Yes |
| **Routing key** | Routing key of every message sent to the exchange, also used to bind the queue. Empty: the queue name. Ignored without an exchange. | Empty |

Good to know:

- Messages are persistent and carry the header `content-type: application/json`.
- With an exchange, other queues bound to it (by your consumers) receive the messages too, as the
  exchange type decides. A message that reaches no queue is returned by the broker and counted as
  a **fail** with the log *"Message not routed to any queue"*.
- The routing key is fixed per flow. Use different keys per flow (for example
  `weather.station1`) if your consumer needs to tell streams apart by key, or simply put the
  device ID in the message with `{{flow.name}}`.
- Before 0.6.0 the queue was optional and the exchange required. A project that only set an
  exchange and a routing key now asks for a **Queue**: the flow shows the error when you open it.
- **Several flows can send to the same queue.** The simplest way is to make them send to the same
  RabbitMQ [output](#outputs): the queue is set once and all its flows send through one
  connection. Two outputs can also give the same **Queue** (and the same exchange settings, if
  any); then each output opens its own connection. Either way the broker keeps every message in
  the queue and stopping one flow does not affect the others. Give them the same **Message
  Format** so the consumer receives one kind of message. The messages of one tick arrive in the
  order explained for [outputs](#outputs).

---

## Simulation clock and settings

### Ticks

All flows follow one global clock, the **tick**, configured in **Settings → Simulation**:

- **Fixed period:** one tick every N **Milliseconds**, **Seconds** or **Minutes** (default: 1
  second; at most 24 hours).
- **As Fast As You Can:** the next tick starts as soon as the previous one finishes, with no
  wait. Use it to measure the maximum throughput; it may keep a CPU core busy while running.

Each flow sends **one message every N ticks** (its *Every N ticks*). For example, with a tick of
1 second, a flow set to *Every 5 ticks* sends one message every 5 seconds. A flow always sends on
the first tick after START. Changing the tick applies immediately, even while the simulation is
running. While running, the settings show the measured tick rate.

> **Important:** a LOCAL variable advances **once per message that uses it**. A Sinusoidal, Drift,
> Sequential, Boolean duty cycle or Simulated Step variable used by a flow with *Every 5 ticks*
> advances one step every 5 ticks. A GROUP or GLOBAL variable gives **one value per tick**: every
> flow that sends on that tick receives the same value, and it advances one step per tick however
> many flows use it (see [Scopes](#scopes)).

### Pausing the simulation

While the simulation runs, the pause button next to **STOP** (⏸) pauses it: the status turns
**PAUSED**, no flow sends and the clock stops counting ticks. The connections, the output files,
the counters and the [recording](#recording-a-run) stay open.

The same button, now a play button (▶), resumes the run where it left off:

- The output files go on growing: no new file and no new session folder.
- The tick count goes on, and so do *Every N ticks*, the start delays and the
  [event loss](#event-loss) cycles.
- A recording stays one file. A replay at the original pace waits as long as the pause lasted.

**STOP** ends the run, running or paused. A message that a flow had generated but not yet sent
when you paused is not sent: it stays counted as generated.

### Settings

Open them with the ⚙ icon in the top bar. Each category says whether its settings are *Stored on
this device* or *Saved with the project*.

![Appearance settings](docs-assets/user-guide/29-settings-appearance.png)

| Category | Setting | What it does | Default |
|---|---|---|---|
| **Appearance** (device) | **Dark mode** | Light or dark theme. | Light |
| **Save & Storage** (device) | **Auto-save** | Saves the open project file automatically while there are changes. It starts working once the project has been saved to a file. | Off |
| | **Interval (seconds)** | Time between automatic saves. | 30 (5–3600) |
| | **Output folder** | Where every **START** creates its `OUTPUT_FILES_<date>` folder. Type a full path or click **Browse**; **Default** goes back to the default folder. It must be a folder you can write in; the change applies from the next START. The **Output directory** of a File Output flow overrides it. | `~/GenSynth` |
| **Simulation** (project) | **Tick mode** | **Fixed period** or **As Fast As You Can**. | Fixed period |
| | Period value and unit | Length of a tick. | 1 Seconds |
| | **Groups run** | **Parallel** or **Sequential**, see [How the groups run together](#how-the-groups-run-together). | Parallel |
| **About & Updates** (device) | **Check now** | Checks whether a newer version exists; if it does, offers **Update now** and **Release notes** (see [Updating](#updating)). Only in the installed desktop app. | — |
| | **Check for updates at startup** | Shows a notice when a new version is published. It never installs by itself. | On |

![Save and storage settings](docs-assets/user-guide/30-settings-storage.png)

![Simulation settings](docs-assets/user-guide/31-settings-simulation.png)

![About and updates settings](docs-assets/user-guide/42-settings-updates.png)

---

## Variables

Variables generate the values of your messages. GenSynth has six types:

| Type | Use it for | Patterns / modes |
|---|---|---|
| [Numeric](#numeric-variables) | Measurements and counters: temperature, speed, load, battery level. | Random, Constant, Sequential, Distribution, Formula, Sinusoidal Wave, Linear Drift; optional noise and spikes. |
| [String](#string-variables) | Identifiers, serial numbers, status texts, malformed data. | Random, Regex, Fixed, Template, Mask/IoT; optional data corruption. |
| [List](#list-variables) | Categories, exact scripted sequences, state machines, arrays of values. | Weighted Random, Sequential, Shuffle, Markov Chain, Fixed Subset. |
| [Boolean](#boolean-variables) | Flags and ON/OFF states: doors, motors, alarms. | Constant State, Probability Ratio, Flip Interval, Burst Mode, Markov Chain, Duty Cycle, Alternating Toggles. |
| [Temporal](#temporal-variables) | Timestamps and simulated event time. | Wall Clock, Simulated Step, Backfill Historical, Fixed; optional clock drift. |
| [Point](#point-variables) | Positions on a plane, in space or on a map. | Fixed Point, Random Point, Random Walk, Circular Orbit / Spiral, Waypoint Navigation, Graph Route. |

**In this chapter:**

- [Creating a variable](#creating-a-variable), [Scopes](#scopes) and
  [The variable editor](#the-variable-editor) apply to every type, including
  [inheriting a value from a list](#inherit-value-from-parent-scope-list) and
  [conditional rules](#conditional-rules).
- Then one section per type, linked from the table above, with its fields, patterns and typical
  uses.

### Creating a variable

In the right panel, choose the scope tab, click **+ ADD** and pick the type. After **Create
Variable**, the editor of the new variable opens in the centre of the window.

![Create variable dialog](docs-assets/user-guide/13-create-variable-dialog.png)

| Field | What it does |
|---|---|
| **Identification Name** | The name you use in templates (`{{name}}`). It must be unique in its place (flow, group or globally); GenSynth reports a duplicate name before you create the variable. In the variable editor, an empty or taken name is not applied: a warning appears and the variable keeps its previous name until you type a free one. |
| **Base Type** | Numeric, String, List, Temporal, Point or Boolean. |
| **Accessibility Scope** | LOCAL, GROUP or GLOBAL (see below). |
| **Description (Optional)** | A note for yourself (not saved in the project file). |
| **Target Flow Assignment** / **Target Group Assignment** | The flow (LOCAL) or group (GROUP) the variable belongs to. |

> **Tip:** use names made of letters, digits and underscores (`wind_speed`, `windSpeed`). Dots
> break template references, and spaces or hyphens break formulas. Do not use the names `uuid`,
> `ts` or `n`: the built-ins take precedence.

### Scopes

| Scope | Reachable from | Use it for |
|---|---|---|
| **LOCAL** | Only its flow. Copied when the flow is cloned. | Anything that belongs to one device: its sensors, its state, its clock. |
| **GROUP** | Every flow of its group. Copied when the group is cloned. | A value that the whole group must share in the same instant, such as the outdoor temperature of a site or a common setting. |
| **GLOBAL** | Every flow. | Values shared by every group in the same instant, and the lists that other variables inherit from. |

> **Important:** a GROUP or GLOBAL variable gives **one value per tick, the same for every flow
> that uses it**. If three stations use a GROUP `temperature`, the three messages of a tick carry
> the same temperature, and a sequence or a drift advances one step per tick. A GLOBAL variable
> does the same for the flows of every group. To give each device its own sensor, create LOCAL
> variables (or configure one flow and clone it).
>
> Because their value is the same for every flow, a GROUP variable can only read (in its rules,
> formulas, templates or inherited list) the GROUP variables of its group and the GLOBAL ones, and
> a GLOBAL variable only the GLOBAL ones. A GROUP or GLOBAL variable that reads a LOCAL variable
> stops the simulation from starting, with a message that names both.

When names clash, the closest scope wins: LOCAL, then GROUP, then GLOBAL. Use the
`{{local.…}}` / `{{group.…}}` / `{{global.…}}` form to be explicit.

### The variable editor

Click a variable in the right panel to open it.

- **Identity:** **Name**, **Scope**, **Target Flow** / **Target Group** and **Description**. You can
  move a variable to another scope or flow here.
- **Configuration:** the **Visual Editor** tab (fields of the type), the **Rules** tab
  ([conditional rules](#conditional-rules)) and, for Point variables, **Spatial Boundaries**.
- **Discard** reverts the unsaved changes of the variable; **Delete** removes it.

Changes are applied immediately. If the simulation is running, the edited variable restarts from
its initial state (a sequence starts again, a drift goes back to its start value).

#### Inherit value from parent-scope List

Numeric, String, Boolean, Temporal and Point variables start with the check box **Inherit value
from parent-scope List**. When it is ticked, the variable takes its value from a GLOBAL or GROUP
List variable instead of its own pattern. The check box is disabled while there is no list the
variable can read from; hovering over it says which list to create first. List variables do not
have it (a list only has its own items), and neither does the generator of a list's Dynamic
Generator item.

| Field | What it does |
|---|---|
| **Source List Variable** | The list to read from. A GLOBAL variable reads only GLOBAL lists; a GROUP or LOCAL variable also reads the GROUP lists of its group. LOCAL lists cannot be shared. |
| **Item Selection Mode** | **Random Item:** a random item of the list on every value. **Specific Fixed:** always the item chosen in **Compatible Specific Item**. **Inherited Generation:** items are picked as the list picks them (its strategy, weights, order and Markov matrix), but the variable keeps its own position, so it does not move the list's sequence. Not available for a **Fixed Subset** list, which returns all its items at once. |

With Random Item and Specific Fixed the item is chosen independently of the parent list's own
strategy. Literal items are text (a
Numeric variable converts them to a number, a Boolean reads `true`); dynamic items generate a new
value each time. If the item cannot be converted, the variable falls back to its own pattern.

#### Conditional rules

![Conditional rules](docs-assets/user-guide/28-conditional-rules.png)

In the **Rules** tab, **Add Rule** creates a rule that replaces the value of this variable when a
condition on another variable is true.

| Field | What it does |
|---|---|
| Variable | The variable to watch (suggestions show the ones you can reach: a GROUP variable watches GROUP and GLOBAL variables, a GLOBAL variable only GLOBAL ones). |
| Operator | **EQUALS**, **NOT EQUALS**, **GREATER THAN**, **LESS THAN** or **CONTAINS**. Numbers are compared as numbers; anything else as text. |
| Value | The value to compare with. |
| **Overrides Configuration** | The value to send while the condition holds. |

How rules work:

- The watched variable is generated first, and the rule sees the same value that goes into the
  message.
- Rules are checked in order; the **first** rule that matches wins. When none matches, the
  variable uses its normal pattern.
- The **Overrides Configuration** is the same visual editor as the variable itself. While the
  rule matches, the variable is generated from that configuration: for example a temperature that
  is normally Random 15–30 can become **Random 40–120** while a `condition` variable equals `Rain`.
  When the rule stops matching, the normal pattern takes over again.
- A fixed replacement also works: choose **Constant** (Numeric) and type the **Constant Value**,
  choose **Fixed** (String) and type the **Constant String Value**, or set **Initial State**
  (Boolean, pattern **Constant State**).
- If the override is left empty, the rule sends its comparison **Value** instead.

> **Tip:** as soon as you change any field of the override, the pattern shown in its editor is
> saved with it (Random for Numeric, for example), so the rule generates exactly what the editor
> shows. In Boolean overrides the **Initial State** starts OFF, like a new Boolean variable.

Typical uses: an alarm flag that is `true` when the temperature is above a threshold, a fan speed
that jumps to its maximum when a machine is in `FAULT`, a status text that follows a numeric value.

---

### Numeric variables

![Numeric – Random](docs-assets/user-guide/14-numeric-random.png)

**Common fields** (shown for every pattern except Constant, which hides the range and precision):

| Field | What it does | Default / range |
|---|---|---|
| **Minimum** / **Maximum** | Range of the Random, Distribution and Sequential patterns and limits of Drift. | 0 / 100 |
| **Initial Value** | Optional. First value emitted by the **Random** and **Sequential** patterns; also the start of **Linear Drift** when its own Initial Value is empty. Must be inside the range. | Empty |
| **Precision** | **Float** (decimals) or **Integer** (whole numbers; other patterns drop the decimals, 23.9 → 23). | Float |
| **Decimal Places** | Rounding of Float values. | 2 (0–10) |
| **Prefix** / **Padding** / **Suffix** | Text added before and after the number, and zero padding of the integer part (`001` turns 5 into `005`). Any of them turns the value into text. | Empty |
| **Generation Pattern** | Random, Constant, Sequential, Distribution, Formula, Sinusoidal Wave or Linear Drift. | Random |
| **Virtual Clock Delta (seconds / tick)** | Simulated seconds that pass between two values. Only used by Sinusoidal Wave and Linear Drift. | 1.0 |

#### Random

Uniform random value between Minimum and Maximum. With **Integer** precision every whole number
from Minimum to Maximum, both included, is equally likely.

| Field | What it does | Default |
|---|---|---|
| **Step size difference** | When greater than 0, values are Minimum + k × step (k = 0, 1, 2…, up to Maximum). Must be positive and not larger than the range; 0 disables it. | 0 |

*When to use it:* noisy readings with no memory (temperature samples, ping times).

#### Constant

| Field | What it does | Default |
|---|---|---|
| **Constant Value** | The value sent every time. Type it: an untouched field sends 0. | — |
| **Oscillation Margin (+/-)** | When greater than 0, a uniform random amount between −margin and +margin is added. The result is kept inside the (hidden) Minimum–Maximum range, so if your constant is outside 0–100 set the range first under another pattern. | 0 |

*When to use it:* fixed attributes (a firmware version, a set point), or a nominal value with a
little jitter.

#### Sequential

![Numeric – Sequential](docs-assets/user-guide/15-numeric-sequential.png)

Plays a curve that you draw, point by point, and loops it forever.

| Control | What it does | Default / range |
|---|---|---|
| **Ticks** | Length of the curve: points are placed at positions 0…N, so the curve has N + 1 points. | 10 (2–50) |
| Points | Drag each point up or down to set its value (between Minimum and Maximum, rounded to 2 decimals). | Sine wave |
| **Sine Wave**, **Ramp**, **Triangle**, **Flat Line** | Redraw the whole curve with a preset shape. | — |

How it plays: every drawn point is sent once per cycle, from position 0 to position N, and then
the curve starts again. With **Ticks** = 10 a cycle has 11 values. The **Sine Wave** and
**Triangle** presets are drawn over those N + 1 steps, so the loop does not repeat a value at the
joint. When **Initial Value** is set, it replaces the first value only.

*When to use it:* deterministic scripted shapes that repeat exactly, such as a daily cycle or a
staircase that crosses a threshold at known moments. For exact typed values, a
[List with Sequential strategy](#list-variables) is even easier.

#### Distribution

![Numeric – Distribution](docs-assets/user-guide/16-numeric-distribution.png)

| Field | What it does | Default |
|---|---|---|
| **Probability Distribution** | **Uniform:** every value in the range is equally likely. **Normal / Gaussian:** bell curve centred on the middle of the range, with standard deviation (Maximum − Minimum) / 6, so almost all values fall inside the range (the rare ones outside are cut to the limits). **Exponential:** many values near Minimum and fewer towards Maximum (mean Minimum + range/5, cut at Maximum). **Custom Weighted Equalizer:** you draw the shape. | Uniform |

**Custom Weighted Equalizer:**

| Control | What it does | Default / range |
|---|---|---|
| **Intervals** | Number of value ranges (bars). Changing it resets the bars to uniform. | 5 (2–15) |
| Bar slider | Weight of each range: the probability of picking it is its weight divided by the sum of weights. | 50 (0–100) |
| **TO** | Upper limit of a range (the next range starts there). | Equal splits |
| **Boundary** | How the limits are included: **Right [A, B)**, **Left (A, B]** or **Split (50/50)**. | Right |
| **Uniform**, **Normal**, **Decay**, **Skewed** | Presets for the weights. | — |

*When to use it:* realistic histograms (most readings normal, a few high), bimodal data, or rare
categories of values.

#### Formula

![Numeric – Formula](docs-assets/user-guide/17-numeric-formula.png)

Computes the value from other variables with a mathematical expression, for example
`{{temperature}} * 1.8 + 32` or `100 - {{temperature}} * 2`.

- Reference variables with `{{name}}` (or `[name]`), using the bare name, without scope or
  sub-property. Type `{{` to autocomplete; references are green when valid and red when the
  variable is unknown or out of scope.
- Operators `+ - * / ^ %`, parentheses, the constants `pi` and `e`, and functions such as `abs`,
  `sqrt`, `pow(x, y)`, `exp`, `log`, `log10`, `sin`, `cos`, `tan`, `floor`, `ceil` and `signum`.
- The referenced variables are generated first, and the formula sees exactly the values that go
  into the same message. Numeric variables with prefix or suffix are read as numbers.
- Circular references (A uses B and B uses A) are rejected. An expression that cannot be evaluated
  gives 0 and a warning in the logs.
- Noise and spikes are applied after the formula, so `Formula + Noise` gives a correlated but not
  identical signal.

*When to use it:* correlated sensors (dew point from temperature and humidity, fuel use from engine
speed), unit conversions, derived alarms.

#### Sinusoidal Wave

![Numeric – Sinusoidal](docs-assets/user-guide/18-numeric-sinusoidal.png)

value = **DC Offset Level** + **Amplitude** × sin(2π × **Frequency** × t + **Phase Shift**),
where t = (n − 1) × **Virtual Clock Delta** for the n-th value.

| Field | What it does | Default |
|---|---|---|
| **Frequency (Hz)** | Cycles per simulated second. The period is 1 / Frequency seconds. | 0.05 (20 s period) |
| **Amplitude** | Half the distance between the peak and the trough. | 10.0 |
| **Phase Shift (rad)** | Shifts the wave in time (π/2 ≈ 1.571 starts at the peak). | 0.0 |
| **DC Offset Level** | The centre line of the wave. | 0.0 |

The wave is not limited by Minimum/Maximum: it goes from Offset − Amplitude to Offset +
Amplitude.

> **Tip:** choose a period much longer than the Virtual Clock Delta. The default (0.05 Hz with
> 1 s per value) gives a cycle of 20 values. A period equal to the delta (1 Hz with 1 s per value)
> samples the same point of the wave every time and produces a flat line. For a cycle of 60 values
> with a delta of 1 s, use Frequency = 1/60 ≈ `0.0167`.

*When to use it:* periodic signals such as day/night temperature, tides, vibration, load cycles.

#### Linear Drift

![Numeric – Drift](docs-assets/user-guide/19-numeric-drift.png)

value = start + **Drift Rate** × t, where t = (n − 1) × **Virtual Clock Delta**.

| Field | What it does | Default |
|---|---|---|
| **Drift Rate (units/s)** | Change per simulated second; negative values go down. With a delta of 1 s, it is the change per value. | 0.5 |
| **Initial Value** | Start value; when empty, the common **Initial Value**, or else **Minimum**. | Empty |
| **Boundary Collision Mode** | What happens at Minimum/Maximum. **CLAMP:** stays at the limit. **WRAP / RESET:** jumps back to the opposite limit and keeps drifting (a sawtooth). **BOUNCE:** reverses direction at each limit, a triangle wave between Minimum and Maximum (for example 6, 8, 10, 8, 6, 4…). | CLAMP |

*When to use it:* sensor degradation, slow leaks, battery discharge, wear, a creeping
calibration error. Combine with Noise for a realistic signal.

#### Noise and spikes

![Numeric – Noise and spikes](docs-assets/user-guide/20-numeric-noise-spikes.png)

Two optional layers, available for every pattern, are applied in this order: pattern → noise →
spike. Neither is limited by Minimum/Maximum.

**Noise Injection (Jitter / Gaussian)** — click **Disabled/Enabled** to toggle:

| Field | What it does | Default |
|---|---|---|
| **Noise Type** | **Gaussian Noise (N(0, σ²))** adds a normally distributed amount; **Uniform Jitter (± Noise)** adds a uniform amount. | Gaussian |
| **Standard Deviation (σ)** | Spread of the Gaussian noise (about 68 % of the values move less than σ). | 1.0 |
| **Jitter Amplitude (±)** | Maximum amount of the uniform jitter. | 1.0 |

**Anomaly Injection / Spikes** — on every value, with some probability, the value is replaced by
an anomaly:

| Field | What it does | Default |
|---|---|---|
| **Spike Probability (Pspike %)** | Chance of a spike on each value, in percent. | 5 (0–100) |
| **Spike Mode** | **Fixed Offset (± Mag):** adds or subtracts **Offset Magnitude (±)** (random sign). **Critical Range (Min..Max):** replaces the value by a random value between **Min Spike Value** and **Max Spike Value**. **Multiplier (Base × K):** multiplies the value by **Multiplier Factor (K)**. | Fixed Offset |
| **Offset Magnitude (±)** | Size of a fixed-offset spike. | 50.0 |
| **Min Spike Value** / **Max Spike Value** | Range of critical-range spikes. | 100.0 / 200.0 |
| **Multiplier Factor (K)** | Factor of multiplier spikes. | 2.0 |

*When to use it:* threshold-crossing anomalies, glitches and outliers that your CEP rules must
detect (or ignore).

---

### String variables

![String](docs-assets/user-guide/21-string.png)

#### String: modes

Choose the **String Generation Mode** with the tabs (hover over a tab for a short description):

| Mode | Fields | What it produces |
|---|---|---|
| **Random** | **Fixed Length** (default 8, > 0) | Random letters and digits (`a-z`, `A-Z`, `0-9`). |
| **Regex** | **Regex Pattern** | A random text that matches the regular expression, e.g. `WS-[0-9]{3}` → `WS-482`, `(OK\|WARN\|FAIL)` → `WARN`. |
| **Fixed** | **Constant String Value** | Always the same text. |
| **Template** | **Dynamic Template String** | A text built from other variables, e.g. `DEV-{{site}}-{{zone}}`. Use bare names (no scope, no sub-properties); type `{{` to autocomplete. |
| **Mask/IoT** | **Preset Format Mask**, **Custom Format Pattern**, **Case Formatting** | Formatted identifiers, see below. |

When you switch to a mode whose field is empty, GenSynth fills in a working example (Regex
`[A-Z]{3}-[0-9]{4}`, Fixed `active`, Template `DEV-001`, Mask/IoT **Random Alphanumeric**
`????????`).

#### String: masks

**Mask/IoT presets:** **MAC Address**, **IPv4 Address**, **IPv6 Address**, **UUID v4**,
**Random Alphanumeric** and **Custom Format Mask**. The last two use the **Custom Format Pattern**
(default `????????` and `SENSOR-####-$$$$`; an empty pattern generates empty strings):

| Symbol | Replaced by |
|---|---|
| `#` | A digit 0–9 |
| `@` | A letter |
| `$` | A hexadecimal digit 0–F |
| `?` | A letter or a digit |
| Anything else | Copied as written, letters and digits included |

For example `MSG-###-?` → `MSG-482-K` and `SN-@@-$$$$` → `SN-QD-9F3A`. **Case Formatting** applies
only to the letters generated by `@`, `$` and `?`: **UPPERCASE**, **lowercase**, or **Mixed Case**
(either case at random, e.g. `qD-9f`). The text you write around the symbols is never changed.

#### String: data corruption

**Simulate Data Corruption** (switch) damages some values on purpose:

| Field | What it does | Default |
|---|---|---|
| **Anomaly Mode** | **Truncate end of string**, **Inject anomalous characters** (symbols), **Replace characters randomly** (with `?`), **Inject Null Byte (\0)**, or **Mixed / Random corruption** (one of them at random). | Mixed |
| **Probability** | Chance of corrupting each value, from 0 to 1 (0.05 = 5 %). | 0.05 |
| **Magnitude (Chars affected/Truncated)** | How many characters are removed, injected or replaced. | 1 |

*When to use it:* device IDs, serial numbers, firmware strings, status texts, and malformed data
to test the robustness of your consumers.

---

### List variables

![List](docs-assets/user-guide/22-list.png)

A list picks values from items that you define.

| Field | What it does | Default |
|---|---|---|
| **Selection Strategy** | How the next item is chosen (see below). | Weighted Random |
| **Add Item** | Adds an item. | — |
| Item type | **Literal** (a fixed value you type in **Value (Literal)**) or **Dynamic Generator** (a small Numeric, String, Boolean or Temporal generator; click **Configure Item** to set it up). | Literal |
| **Weight** | Relative probability of the item (Weighted Random only). Weights do not need to add up to 100. | 1 (≥ 0) |
| Move Up / Move Down / Delete | Reorder or remove items. The order matters for Sequential, Markov and Fixed Subset. | — |

#### List: selection strategies

| Strategy | What it does | When to use it |
|---|---|---|
| **Weighted Random (Probabilistic)** | Picks one item at random, according to the weights. | Categories with realistic frequencies (`OK` 90 %, `WARN` 9 %, `FAIL` 1 %). |
| **Sequential (Round-Robin)** | Item 1, 2, 3… then back to item 1. | Exact scripted sequences: type the values and they come out in order, every time. |
| **Shuffle (No repeat until exhausted)** | All items in random order, without repeating until all have been used, then reshuffles. | Visiting every value once per cycle in an unpredictable order. |
| **Markov Chain (State Transition Matrix)** | The next item depends on the current one, with the probabilities of the matrix. | State machines (IDLE → RUNNING → FAULT…). |
| **Fixed Subset / Entire List (Returns array of items)** | Returns all the items at once, as a JSON array. Reach single items with `{{name.item0}}`, `{{name.item1}}`… | Sending a vector of readings, or several related values that change together. |

Literal items are inserted as written: in JSON, quote text items (`"{{condition}}"`) and leave
numeric items unquoted. Dynamic items generate a new value each time they are picked. A list only
has its own items: it cannot inherit items from another list.

#### List: Markov chain

![List – Markov](docs-assets/user-guide/23-list-markov.png)

The **Markov Transition Probability Matrix** has one row per current state (**From**) and one
column per next state (**To**). Each cell is the probability of moving from the row state to the
column state, as a fraction between 0 and 1 (the title says **(0–1 per row)**). Cells show up to
three decimals, and an empty cell counts as 0. Rows are normalised, so they do not need to add up
to exactly 1. Adding or deleting an item rescales the other probabilities of each row so that it
still adds up to 1.

- The chain starts in the first item of the list as shown (after Move Up / Move Down), and the
  first value sent is that item.
- A row with all zeros is a dead end: the chain stays in that state forever.
- An item without a row (for example in a project file edited by hand) shows an even row: it
  moves to any item with the same probability until you edit it.
- A high value on the diagonal makes states "sticky" (long runs of the same state).

Example for a machine (rows = from, columns = to):

| From \ To | IDLE | RUNNING | FAULT |
|---|---|---|---|
| IDLE | 0.7 | 0.3 | 0 |
| RUNNING | 0.1 | 0.85 | 0.05 |
| FAULT | 0.5 | 0 | 0.5 |

---

### Boolean variables

![Boolean](docs-assets/user-guide/24-boolean.png)

| Field | What it does | Default |
|---|---|---|
| **Generation Pattern** | See the table below. | Constant State |
| **Initial State** | Starting value (ON = `true`). The Constant pattern always sends it; the cyclic patterns start from it. | OFF (`false`) |

#### Boolean: patterns

| Pattern | Fields | Behaviour |
|---|---|---|
| **Constant State (Fixed ON/OFF)** | — | Always the **Initial State**. |
| **Probability Ratio P(true)** | **Probability P(true)** (0–1, default 0.5) | Each value is `true` with that probability, independently. |
| **Flip Interval (Periodic Inversion)** | **Flip Interval N (cycles)** (≥ 1, default 1) | N values with the initial state, then N with the opposite one, and so on. |
| **Burst Mode (Active Burst Cycles)** | **Burst Active (ticks)** (≥ 1, default 5), **Burst Idle (ticks)** (≥ 0, default 5) | `true` during the active values, `false` during the idle ones, repeating. Start the Initial State OFF to begin with an idle period. |
| **Markov Chain (Digital Transitions)** | **P(TRUE → TRUE)** (default 0.8), **P(FALSE → TRUE)** (default 0.2) | Random two-state chain: high P(TRUE → TRUE) gives long `true` runs, low P(FALSE → TRUE) gives long `false` runs. |
| **Duty Cycle (ON/OFF Durations)** | **ON Duration (ticks)**, **OFF Duration (ticks)** (≥ 1, default 1) | Same as Burst Mode, for an ON/OFF device such as a pump or heater. |
| **Alternating Toggles** | **Alternation Interval (ticks)** (≥ 1, default 1) | Same as Flip Interval. |

The durations count values of the variable, not global ticks (see [Ticks](#ticks)).

*When to use it:* door open/closed, motor on/off, alarm flags, "burst" windows that drive other
variables through [conditional rules](#conditional-rules).

---

### Temporal variables

![Temporal](docs-assets/user-guide/25-temporal.png)

#### Temporal: advance mode

**Advance Mode** sets how the dates move forward:

| Mode | Fields | What it produces |
|---|---|---|
| **Wall Clock (Real System Time)** | — | The computer's current time when the message is generated. |
| **Simulated Step (Incremental Tick)** | **Start Date (ISO)**, **Step Duration (ms)** (default 1000) | Start, start + step, start + 2 × step… one step per value. An empty start means the moment the simulation starts. |
| **Backfill Historical (Mass Range)** | **Range Start (ISO)**, **Range End (ISO)**, **Sampling Strategy**, **Step Duration (ms)** (default 60000) | Dates inside a past range. **Sequential Step** walks from start to end in steps and wraps around; **Random Uniform in Span** picks random dates. Empty range: the last 7 days; empty end: one hour after the start. |
| **Fixed (Constant Timestamp)** | **Fixed Date/Time (ISO)** | Always the same date. Empty: the moment the simulation starts. |

Write ISO dates with a time zone, e.g. `2026-01-01T00:00:00Z` (dates without `Z` or an offset
are ignored).

#### Temporal: clock drift

**Clock Drift / Skew (NTP Jitter)** (switch) imitates imperfect device clocks:

| Field | What it does | Default |
|---|---|---|
| **Drift Mode** | **Random Jitter (± Bounds):** adds a random amount between −max and +max ms to each value, so timestamps can arrive slightly out of order. **Constant Static Shift:** adds a fixed number of ms. **Progressive Drift / Tick:** adds n × rate ms to value n (counting from 0), a clock that runs fast or slow. | Random Jitter |
| **Max Jitter Bound (ms)** / **Static Shift (ms)** | Size of the jitter or of the shift. | 0 |
| **Drift Rate (ms / tick)** | Extra ms per value for Progressive Drift. Works in every advance mode (Wall Clock, Simulated Step, Backfill with both strategies, Fixed). | 1.0 |

#### Temporal: output format

**Output Category & Formatting** sets how the date is written:

| Field | What it does | Default |
|---|---|---|
| **Output Category** | **Date Only**, **Full Timestamp** or **Time Only**. Changing it selects the first preset of the category. | Full Timestamp |
| **Format Preset** | Date only: `yyyy-MM-dd`, `dd/MM/yyyy`, `MM-dd-yyyy`, `yyyy.MM.dd`. Full: `yyyy-MM-dd'T'HH:mm:ss.SSSZ`, `ISO_INSTANT`, `UNIX_TIMESTAMP`, `yyyy-MM-dd HH:mm:ss`. Time only: `HH:mm:ss`, `HH:mm`, `HH:mm:ss.SSS`, `hh:mm a`. | `yyyy-MM-dd'T'HH:mm:ss.SSSZ` |
| **Custom Format** | Any Java `DateTimeFormatter` pattern, or `UNIX_TIMESTAMP` for epoch milliseconds (a number). Month and day names (`MMMM`, `EEEE`) are always in English, whatever the computer's language. | — |
| **Time Zone** | Zone used to format the date, e.g. `UTC`, `Europe/Madrid`, `-05:00`. Empty: the computer's zone. | Empty |

> **Tip:** for event time, use `UNIX_TIMESTAMP` (a number, no quotes in JSON). For readable text,
> use the `ISO_INSTANT` preset, which writes ISO-8601 in UTC (`2026-01-01T00:00:00Z`) whatever the
> time zone.

---

### Point variables

![Point](docs-assets/user-guide/26-point.png)

Points model positions: a robot on a factory floor, a vehicle on a map, a drone in the air.

#### Point: visual editor

| Field | What it does | Default |
|---|---|---|
| **Coordinate System** | **2D Cartesian (X, Y)**, **3D Cartesian (X, Y, Z)** or **Geospatial (Lat, Lon, Alt)** (WGS84 degrees and an altitude). What a change keeps is explained in [Changing the coordinate system](#changing-the-coordinate-system). | 3D Cartesian |
| **Geospatial Format** | **Decimal Degrees** or **Degrees, Minutes, Sec (DMS)** (text such as `40° 25' 0.48" N`). | Decimal |
| **Boundary Behavior** | What happens when a moving point reaches the limits: **Clamp (Stop at boundary)**, **Bounce (Rebound velocity)** or **Wrap (Toroidal space)**. | Clamp |
| **Movement Pattern** | See below. | Random Point |
| **Position Jitter / GPS Satellite Noise** + **Random Jitter Noise Radius** | Adds Gaussian noise of that size (in coordinate units; degrees in Geospatial) to every coordinate, like a real GPS. | Off / 0 |

#### Point: movement patterns

| Pattern | Fields | Behaviour |
|---|---|---|
| **Fixed Point (Constant)** | X/Y/Z (Latitude/Longitude/Altitude) | Always the same position. |
| **Random Point (Within bounds)** | — | A new random position inside the region on every value: inside the polygon if you drew one (2D and Geospatial) or inside the drawn shape (3D), and outside forbidden zones. |
| **Random Walk (Continuous step)** | **Max Step Distance** (default 10), **Momentum / Inertia (0 to 1)** (default 0) | Moves a random step of up to Max Step Distance per coordinate from the previous position (when the step is larger than the area, 5 % of the area is used). Inertia keeps the previous direction (smooth paths with values near 1). It starts at the Fixed Point coordinates when they are set and inside the region (the polygon in 2D/Geospatial, the 3D shape in 3D) and outside obstacles; otherwise at a random valid position. It avoids walls and forbidden zones, and in 2D/Geospatial a step never ends outside the custom polygon nor cuts across it: keep Max Step Distance smaller than narrow passages, or the point may wait in place. In Geospatial mode 0.000009° ≈ 1 m, 0.00009° ≈ 10 m, 0.0009° ≈ 100 m. |
| **Circular Orbit / Spiral** | **Orbit Radius** (default 10), **Angular Speed (rad/tick)** (default 0.1), **Spiral Rate (+/- r/tick)** (default 0) | Circles around the centre of the region (the centre of the bounding box), whatever Min X is; a spiral rate grows or shrinks the radius on each value. 2π / angular speed values make a full turn. |
| **Waypoint Navigation** | The [waypoint editor](#point-waypoint-editor), **Loop Path** (default on), **Interpolation Steps** (default 1) | Travels along the waypoints in order. Each segment takes Interpolation Steps values: each waypoint appears once, followed by Steps − 1 evenly spaced points towards the next one. With **Loop Path** on, after the last waypoint it travels back to the first and repeats (a lap takes Steps × number of waypoints values); off, it stops on the last waypoint. The generator uses the waypoints as they are (it does not clamp them); in 2D and Geospatial the editor rejects points outside the region or in forbidden zones. Available in 2D, 3D and Geospatial. |
| **Graph Route (Connected Graph Path)** | See below (2D and Geospatial only) | Moves along the edges of a graph of nodes that you draw. |

#### Point: waypoint editor

With the **Waypoint Navigation** pattern, the **Visual Editor** shows the waypoint editor.

![Waypoint editor in 2D, with a region and an obstacle](docs-assets/user-guide/39-waypoint-editor-2d.png)

| Element | What it does | Default |
|---|---|---|
| **WAYPOINTS** | Title, with the number of waypoints (*N waypoints*). | — |
| **Loop Path** | On: after the last waypoint the point travels back to the first and repeats the path. Off: it stops on the last waypoint. | On |
| **Interpolation Steps** | Values per segment, a whole number of at least 1. Applied when you leave the field or press `Enter`. | 1 |
| **Clear** | Deletes every waypoint after asking *Clear all waypoints?* (**Yes** / **No**; `Esc` cancels). | — |
| **Fullscreen** | 2D and Geospatial: opens the editor on the whole window, with the plane or map on the left and the table on the right. **Exit Fullscreen** or `Esc` go back; the map keeps its view. | — |
| Visual area | A plane in 2D or a map in Geospatial, see below. | — |
| Table | One row per waypoint, see below. | — |

**Visual area:**

- **2D:** a plane with the region (the dashed min/max box, plus the polygon if you drew one), the
  enabled obstacles in red, the numbered path and, when **Loop Path** is on and there are 3 or more
  waypoints, a dashed segment that closes the loop. Both axes use the same scale.
- **Geospatial:** a map (OpenStreetMap tiles, or a technical grid when there is no connection) with
  the region polygon or the min/max rectangle, the obstacles, the path with numbered markers and
  the closing line. It fits the region when it opens; double-clicking does not zoom.
- **3D:** there is no visual editor; the editor asks you to *Enter the coordinates in the table*.

On the 2D plane and on the map (the hint line says *Click to add · Drag to move · Right-click or
Delete to remove*):

- click empty space to append a waypoint at the end of the path (a click just outside the edge of
  the region places it on the edge);
- drag a waypoint to move it: the move is applied when you release the mouse. The waypoint stops at
  the edge of the region, and it turns red (with its segments) while the drop would be rejected,
  for example inside a forbidden zone; a rejected drop goes back;
- right-click a waypoint to delete it, or click it to select it and press `Delete` or `Backspace`.

![Waypoint editor on the map](docs-assets/user-guide/40-waypoint-editor-map.png)

**Table:** columns **#**, **X**, **Y** and **Z** (**Lat**, **Lon** and **Alt** in Geospatial; no
Z in 2D), with ↑ / ↓ on each row to move the waypoint up or down in the path and ✕ to delete it.
**+ Add waypoint** adds one at the centre of the region (the first) or next to the last one
(shifted 5 % of the region span), with the same Z or altitude; when that place is not valid (outside
a custom polygon, inside an obstacle) it looks for the nearest valid one. The fields
are applied when you leave them or press `Enter`; text that is not a number is rejected, latitude
is limited to ±90 and longitude to ±180.

**Validation:** in 2D and Geospatial, a waypoint inside a forbidden obstacle or outside the region,
or a segment that crosses a wall or a forbidden zone or leaves the region, is rejected; a waypoint
on the edge of the region, or a segment along it, is valid. In 3D, a waypoint outside the 3D shape
is rejected. A red warning appears over the editor (✕ closes it) and the value goes back.

Waypoints that were already stored and are no longer valid (for example after changing the region
in **Spatial Boundaries**) are drawn in red, their row number turns red (hover it to see why), and a
notice above the editor counts them. The generator follows the path as it is, so fix or move them.

#### Point: graph route

Draw the graph on the canvas or map of the route editor with its tools. A hint line at the
top-right of the editor reminds you what the active tool does.

| Tool | What it does |
|---|---|
| **Add & Extend** | Click empty space to add a node linked to the selected one (the first click places the first node). Clicking an existing node does not add a new one. |
| **Connect Nodes** | Click the origin, then the target, to link two existing nodes. `Esc` cancels a pending connection. |
| **Select / Move** | Click a node to select it: it becomes the origin of the next Add & Extend step. |
| **Delete** | Click a node or an edge to delete it. |
| Trash button | Clears the whole graph. |

![Route editor in 2D with the Select / Move tool](docs-assets/user-guide/38-route-editor.png)

- Drag a node to move it, with **Add & Extend** or **Select / Move**, on the 2D canvas and on the
  map. The move is applied when you release the mouse.
- Selecting a node lets you rename it and edit its coordinates; the name and the coordinates are
  applied when you leave the field or press `Enter`.
- The 2D canvas uses the same scale on both axes (a 200 × 100 region looks twice as wide as it is
  tall) and its grid fills the canvas. On the map, the bounding box is drawn as a rectangle when
  the region has no polygon.
- Edges cannot cross forbidden zones. Warnings appear over the top of the editor and can be closed
  with their dismiss button.
- **Fullscreen** opens the editor on the whole window and keeps the current map view; `Esc` exits
  fullscreen (when no connection is pending). Double-clicking the map does not zoom it.

| Field | What it does | Default |
|---|---|---|
| **Graph Navigation Mode** | **Random Neighbor (Graph Walk):** at each node, go to a random connected node. **Fixed Sequence (Node Path):** follow the order you build in **Fixed Sequence Path Order** (pick the start node, then add neighbours; **Clear Path** empties it). A node can appear more than once (A → B → A → C). | Random Neighbor |
| **Ticks Per Edge (Interpolation)** | Number of values needed to travel an edge (1 = jump from node to node). | 1 |
| **Pause Probability (0.0 - 1.0)** | Chance of stopping when arriving at a node. | 0 |
| **Pause Duration (Ticks)** | How many values the stop lasts. | 0 |
| **Prevent Cyclic Loops (Anti-Backtracking)** | Random Neighbor avoids the last visited nodes when it has another choice. | On |
| **Loop Sequence** | Fixed Sequence starts again at the end; otherwise it stays at the last node. | On |

The value then includes `nodeId`, `nodeName`, `targetNodeId`, `targetNodeName` and `isPaused`,
handy for "vehicle arrived at depot" events.

#### Point: spatial boundaries

![Spatial Boundaries tab with a 2D region and an obstacle](docs-assets/user-guide/37-point-boundaries-2d.png)

The **Spatial Boundaries** tab sets the region where the point lives.

| Element | What it does | Default |
|---|---|---|
| Visual editor | 2D canvas, 3D view or world map, depending on the Coordinate System (see below). **Fullscreen** opens the editor on the whole window, with presets (**Square**, **Triangle**, **Circle**, **New Region**), zoom and obstacle management (in Geospatial the altitude settings stay in the tab); **Exit Fullscreen**, **Done** or `Esc` close it. | — |
| **Boundary Collision Action** | Same as Boundary Behavior. | Clamp |
| **Outer Envelope Bounding Box (AABB Bounds)** | **Min/Max X, Y, Z** (Latitude, Longitude, Altitude in Geospatial): the box the point lives in. | 0–100 on every axis |
| **Exact Individual Polygon Vertices** | 2D and Geospatial: the vertices of a custom polygon (3 or more), when you drew one. The box then fits the polygon. In 3D the polygon is not used, and the list only shows the footprint of the drawn shape. | — |
| Barriers & obstacles | 2D and Geospatial. **Obstacle Name**, **Type** (**Wall Line Segment** or **Forbidden Interior Polygon**) and **Add Barrier**; each barrier can be disabled or removed. Click a barrier to select it and type the exact coordinates of its vertices (X/Y, or Latitude/Longitude in Geospatial, kept within ±90° and ±180°). Walls block Random Walk steps; forbidden polygons are never entered. | — |
| Altitude (Geospatial) | **Independent Altitude Dynamics Pattern**: **Follow Primary XY Pattern**, **Fixed Altitude** (the value typed in its **Fixed Altitude** field), **Random Elevation (Uniform in Range)**, **Continuous Climb & Descent Walk** (**Max Vertical Step (m/tick)**), **Sinusoidal Hover Oscillation** (**Oscillation Speed (rad/tick)**); **Min/Max Altitude**, **Initial Altitude (Seed)**, **Altitude Measurement Unit** (m, ft, km, mi) and **Datum / Altitude Reference** (MSL, AGL, ELLIPSOID), which are written in the output. | Follow XY, m, MSL |

How editing works in every boundary and route editor:

- A drag is applied when you release the mouse, so each drag is a single change.
- Numeric fields (bounds, coordinates, altitudes) are applied when you leave the field or press
  `Enter`. Text that is not a number goes back to the previous value, and a minimum greater than
  its maximum is swapped with it.

**2D canvas:**

- The view fits the region automatically; there is no fixed grid, and values are not limited to
  ±100. The mouse wheel zooms around the cursor, and a drag continues if the cursor leaves the
  canvas.
- In **Move Boundaries** mode the region vertices take priority; whole obstacles can only be
  dragged in **Move Obstacles** mode.
- Right-click a vertex or an edge for its menu: insert a vertex on an edge (of the region or of
  an obstacle) or delete a vertex (a region keeps at least 3). Vertices take priority; on an edge,
  the menu is the one of the nearest edge within 10 px.
- The presets (**Square**, **Triangle**, **Circle**) fill the current bounding box, so the region
  does not shrink. New obstacles appear at the centre of the region.
- **New Region** asks for confirmation; `Esc` closes it without changes. In the fullscreen
  editor, the first `Esc` closes the confirmation and the second closes the editor.

**3D view:**

- The shape drawn in the 3D view (cube, pyramid, cone or sphere) is the region where points are
  generated: **Random Point** fills its volume, and **Random Walk** and **Circular Orbit** stay
  inside it. The custom polygon is not used in 3D.
- Its footprint is centred on the X/Y bounds. The base is at **Min Z**, or at **Max Z** when the
  height is negative (a cube, pyramid or cone then points down). A sphere rests on Min Z: its
  centre is Min Z + radius.
- The dimensions you never set follow the bounds: width and length are the X and Y spans (100 when
  a span is 0), the height is Max Z − Min Z and the radius is 50.
- Typing new **Min/Max** values resizes the shape to the new box: a cube or pyramid fills it, a
  cone takes the largest circle that fits in X/Y and the whole height, and a sphere the largest
  ball that fits. A shape pointing down keeps pointing down. You can still fine-tune it in the 3D
  view.
- The height handle follows the cursor, and a negative height does not move the base.

![Geofence editor on the map (Fullscreen)](docs-assets/user-guide/27-point-map.png)

**World map (Geospatial):**

- The polygon follows a vertex while you drag it. Latitude is limited to ±90° and longitude to
  ±180°. Drag empty space to pan the map.
- Right-click on the map to add a vertex on the nearest edge; right-click on a vertex to delete it
  (a region keeps at least 3).
- **New Box Region** asks for confirmation first (`Esc` closes it without changes; in the fullscreen
  editor, the first `Esc` closes the confirmation and the second the editor), and keeps the current
  region until you finish drawing the new box (the box can start inside the current region, and
  releasing the mouse outside the map also finishes it). The presets and a new box zoom the map to
  the region.
- The marker icons work offline. The altitude fields are applied when you leave them or press
  `Enter`.
- Enabled walls and forbidden zones are drawn on the map in red, the selected one in amber. They
  are edited in the barriers list below the map, so clicks on the map still edit the region.

> **Tip:** coordinates are sent with full precision (many decimals). Adjust the bounding box to
> your scenario: new point variables start with every axis from 0 to 100, and a point without
> bounds also generates in that region.

#### Changing the coordinate system

Changing the **Coordinate System** keeps as much of the configuration as the units allow:

- **2D ↔ 3D Cartesian** share units, so the region is kept: bounds, polygon and obstacles. The
  waypoints are kept too (a missing Z becomes 0). Graph Route is not available in 3D: going to 3D
  with Graph Route switches the pattern to **Random Point** and drops the route, after asking you
  first.
- **Cartesian ↔ Geospatial** use different units (coordinate units against degrees). GenSynth
  first asks for confirmation, listing what will be lost, and then:
  - resets the bounds to the defaults of the new system: 0 to 100 on every axis in Cartesian, or
    a city-sized area around Madrid in Geospatial;
  - resets the region polygon, the obstacles, the route graph, the waypoints and the fixed point
    (which moves to the centre of the new region);
  - adapts **Max Step Distance**, **Orbit Radius** and the jitter radius to the new units:
    0.0005°, 0.01° and 0 in Geospatial, 10, 10 and 0 in Cartesian.

---

## Recipes for typical event patterns

All the recipes use LOCAL variables in one flow, so they work per device after cloning.

### Threshold crossings with spikes

A temperature that is normally 18–24 °C and occasionally jumps above 35 °C:

- Numeric `temperature`: **Random**, Minimum 18, Maximum 24, **Decimal Places** 1.
- **Anomaly Injection / Spikes**: Spike Probability `2`, Spike Mode **Critical Range**, Min
  Spike Value `35`, Max Spike Value `40`.

About 2 % of the readings cross the threshold, at random moments. For a reading that crosses it
at *known* moments, use the [scripted sequence](#deterministic-scripted-sequences) recipe.

### Periodic signals

A daily cycle between 10 and 30 °C, one reading per simulated minute:

- Numeric `outdoorTemp`: **Sinusoidal Wave**, DC Offset Level `20`, Amplitude `10`,
  Frequency `0.00001157` (1 / 86 400 s), Phase Shift `-1.571` (starts at the minimum),
  **Virtual Clock Delta** `60`.
- Optional: **Noise Injection**, Gaussian, σ `0.3`.

With a tick of 1 second, a whole simulated day passes in 24 minutes.

### Gradual drift

A pressure sensor that loses 0.02 bar per hour from 6.0 bar:

- Numeric `pressure`: **Linear Drift**, Drift Rate `-0.0000056` (bar per second), Initial Value
  `6.0`, Minimum `0`, Maximum `10`, **Virtual Clock Delta** `60`, Boundary Collision Mode
  **CLAMP**, Decimal Places 3.
- Add Gaussian noise (σ `0.01`) so the trend is hidden in realistic readings.

### State machines with Markov lists

- List `machineState`: **Markov Chain**, literal items `IDLE`, `RUNNING`, `FAULT` (in this
  order: the chain starts in `IDLE`), with the matrix shown in [List variables](#list-variables).
- Template: `"state": "{{machineState}}"`.
- Make another variable follow the state with a conditional rule, for example Numeric `rpm`
  (Random 1400–1600) with the rule `machineState EQUALS IDLE` → Constant `0`.

### Bursts

Short bursts of high activity separated by quiet periods:

- Boolean `burst`: **Burst Mode**, Burst Active `5`, Burst Idle `30`, Initial State OFF.
- Numeric `vibration`: Random 0.1–0.5, with the rule `burst EQUALS true` whose override is
  **Random** 8–10.
- The pace of a flow is fixed, so a burst changes the values, not the number of messages. To
  also raise the event rate, model the bursty source as a second flow with a smaller *Every N
  ticks*, and use **Lock group** / **Unlock group** to switch it on and off by hand. For scheduled
  silences, use the outages of [event loss](#event-loss) instead.

### Missing events (lost messages and outages)

A device that loses some readings and goes silent from time to time, to test how your consumer
detects missing data:

- Numeric `seq`: **Linear Drift**, **Minimum** `1`, **Maximum** a large value such as
  `1000000000`, **Precision** **Integer**, **Drift Rate** `1`, **Virtual Clock Delta** `1`. It
  counts 1, 2, 3…, one per message of the flow.
- Template: `{"device": "{{flow.name}}", "seq": {{seq}}, …}`, followed by the readings of the
  device.
- [Event loss](#event-loss) of the flow: **Random loss (%)** `5`, **Outage every N ticks** `300`
  and **Outage length (ticks)** `20`.

About 5 % of the messages are lost at random, and the device is silent during the last 20 ticks of
every 300 (20 s every 5 minutes with a tick of 1 second). Lost messages still advance `seq`, so
the consumer can detect both cases: a jump in `seq` reveals lost messages, and a silence longer
than the usual interval reveals an outage (for example, a CEP pattern "no event from a device for
N seconds").

Use a LOCAL counter rather than `{{n}}`: `{{n}}` is shared by all flows, so it already has gaps
when several flows run.

### Correlated values

- Numeric `temperature`: Random 15–30.
- Numeric `humidity`: **Formula** `95 - {{temperature}} * 1.5` plus Gaussian noise σ `2`
  (humidity falls when temperature rises).
- Boolean `heatAlarm`: **Constant State** with Initial State OFF, plus the rule
  `temperature GREATER THAN 28` whose override sets Initial State ON.

Because a variable has one value per message, `temperature`, `humidity` and `heatAlarm` in the
same message are always consistent.

### Deterministic scripted sequences

To test a CEP rule reliably you often need the exact same input every run.

- **Exact values:** a List with strategy **Sequential (Round-Robin)** and literal items, for
  example `20`, `21`, `23`, `27`, `31`, `33`, `29`, `24`. The values come out in that order and
  repeat. Two lists of the same length in the same flow stay in step, so you can script several
  fields together.
- **Drawn shapes:** Numeric **Sequential** with the curve editor: every point you draw is sent
  once per cycle (see [Sequential](#sequential)).
- Combine with a Simulated Step Temporal variable so the timestamps are also identical in every
  run.

### Several devices with their own IDs

1. Configure one flow completely: template, connector and LOCAL variables.
2. Use `{{flow.name}}` (or a LOCAL String variable) as the device ID in the template.
3. **Clone flow** with the pattern `Device ${index+1}`.

Every clone has its own LOCAL generators, so each device produces its own independent stream.
Clone the whole group to replicate a site with all its devices.

### Simulated event time

- Temporal `eventTime`: **Simulated Step**, Start Date `2026-01-01T00:00:00Z`, Step Duration equal
  to the real interval between two messages of the device (for example `5000` for one reading
  every 5 s), Format `UNIX_TIMESTAMP`.
- Template: `"eventTime": {{eventTime}}` (no quotes).
- For slightly out-of-order events, enable **Clock Drift** → **Random Jitter** with a Max Jitter
  Bound smaller than the step (for example `1500`).
- Run the simulation with **As Fast As You Can** to generate hours of event time in seconds; the
  timestamps stay correct because they come from the variable, not from the computer clock.

---

## Saving and loading

- Projects are saved as **`.gsynth`** files (**Save** / **Save as**), which contain the groups,
  flows, variables and the tick settings. Open them with **Load**; **New** starts an empty
  project.
- **Double-click a `.gsynth` file** (or use *Open with → GenSynth*) to open it in GenSynth, ready
  to edit and save. If GenSynth is already open, the project opens in that window, asking first
  if there are unsaved changes. A `.gsrec` file opens as a recording (see
  [Record and replay](#opening-a-recording)).
- A `*` next to the project name (and next to a group, flow or variable) means there are unsaved
  changes; GenSynth asks before closing or opening another project. Closing the window with
  unsaved changes shows **Close GenSynth**: **Save & Continue** saves and closes, **Discard
  Changes** closes without saving and **Cancel** keeps the window open.
- **Discard** (or `Ctrl + Z`) reverts the selected item to its last saved state.
- **Auto-save** can be enabled in **Settings → Save & Storage**: it saves the open file every N
  seconds while there are changes.

---

## Record and replay

GenSynth can **record** a run in a file and open that file later to read every message, **send
it again** exactly as it was, at the original pace or faster, and **analyse** what was sent. Use
it to repeat a test with the same data, to load a consumer with a known sequence, or to look at
a run after it ends.

### Recording a run

![REC](docs-assets/user-guide/70-record-popover.png)

1. Before **START**, click **REC** (next to START). Its panel proposes a file in the
   `recordings` folder of the output folder, named after the project with the date and time
   (`plant_2026-12-13_10-30-00.gsrec`). Change the path if you want (**Browse…** in the
   window); a name that already exists gets `_2`, `_3`…
2. Choose the **Messages to record**: **Sent**, **Failed** and **Dropped** (by default sent and
   failed).
3. Click **Record next run**. REC turns red: the next START records.

While it records, REC shows the messages and the size of the file so far; the pause button keeps
the file open (the run goes on in it after resuming) and **STOP** closes it. Each START with REC on writes a new file, so **Turn off** in the REC panel when you
do not want to record more runs. REC is not kept when GenSynth closes.

When the file is closed, the **Logs** tab opens and its **Recording saved** line shows its
name, its totals and size, with **Open in replay** and **Show in folder**.

Every message is recorded with its order (`#`), time, tick, group, flow, output, result (and the
reason of a failure), the exact text sent and the value of each variable. The settings of the
groups, flows and outputs are recorded too, **without the passwords**: the replay asks for them.
A message takes about 100-150 bytes in the file, so a long run at full speed makes a big file.

### Opening a recording

- **Replay** in the top bar (in the window, a file dialog; in the browser, type the full path of
  the file), **Load** (it accepts `.gsrec` files too), **Open in replay** after recording, or a
  double click on a `.gsrec` file.

The recording replaces the editor; the project stays loaded behind it, and **Back to editor**
returns to it. **START** is not available while a recording is open. **Open…** opens another
recording.

![Replay](docs-assets/user-guide/71-replay-feed.png)

- **Left panel:** when it was recorded, its duration, messages (sent, failed and dropped) and
  size; its **Outputs**; and its **Flows**. Untick a flow to hide its messages, leave it out of
  the analysis and not send it again.
- **Timeline:** the messages over time, the failed ones in red. The cyan band is the **range**
  that RERUN sends: drag its edges, or drag across the bars for a new one.
- **Feed:** every message, in order. **Columns** chooses what to show (`#`, timestamp, time since
  the previous message, tick, group, flow, output, result and the message), **All results**
  filters by result and **Find in messages** searches the text. It scrolls through millions of
  messages, reading them as needed. Click a message to see its **Exact text sent** and its
  **Variable values**, with **Range starts here** and **Range ends here**; Shift+click another
  row to set the range between both.

### Sending it again (RERUN)

The bar above the timeline sends the messages of the range again, in their order and with the
exact text recorded (dates inside the messages included), to copies of the recorded outputs:

- **Speed:** **Original pace** times **×1**, **×10**, **×100**, **×1000** or **Max** (as fast
  as the outputs take them), or **Fixed rate** in messages per second. Next to it, how long a pass
  takes.
- **Range:** from message `#` to `#`; **All** takes the whole recording.
- **Repeat:** **Once**, **N times** or **Forever** (until **Stop**).
- **Send:** which recorded results to send again (by default only **Sent**, or every result
  recorded when the sent messages were not).

**RERUN** starts; the pause button waits at the next message and resumes from it, and **Stop**
ends the replay. Below the bar, the progress shows the pass, the message being sent, the
messages per second, the sent and failed ones and where the files go; the timeline marks the
message being sent. The range and the outputs cannot change while it runs.

**Outputs:** the replay sends to the outputs recorded, with their settings. The pencil of an
output changes them for the replay (for example another RabbitMQ queue or host) and asks for the
password, which was not recorded (**Password needed** marks the outputs that need it; RERUN asks
for each one and starts once they are saved). These changes are kept until the recording is closed and are never
written anywhere. File Output writes in a new `REPLAY_FILES_<date>` folder inside the output
folder, every pass in the same file: sending a whole recording of a File Output makes the same
file, byte for byte.

A message that the destination rejects counts as failed and the replay goes on; an output that
cannot open (a broker that is not running) stops the replay with the reason. Closing the
recording, or opening another one, stops the replay.

### Analysis

![Analysis](docs-assets/user-guide/72-replay-analysis.png)

The **Analysis** tab, next to **Feed**, sums up the messages of the **Whole recording** or of the
**Replay range**, for the flows ticked (the chips above also tick and untick them):

- **Messages**, **Average rate** (and the peak), **Failed** (share and outputs) and the flows
  and outputs.
- **Messages per second:** one line per flow over time, and the failed ones dashed in red.
- **Variable over time:** the average of a number variable in each interval, with a band from
  the lowest to the highest value, and its lowest, average and highest values.
- **Distribution of values:** a histogram for numbers; for lists, booleans and texts, how many
  times each value was sent (the 20 most frequent, the rest as *other values*).
- **Routes:** the points of a point variable, on the map for latitude and longitude, or on a plane
  for x and y. Each flow has its colour and a ring where its route starts; the slider shows the
  routes up to a share of the messages.

Each flow keeps its colour in every chart. Dates, and texts with more than 50 different values,
are not charted. With millions of messages the analysis takes a few seconds.

### Recording and replaying from the command line

Both editions of the [command line](#command-line) record and replay too, with the same choices as
RERUN in the app:

```text
gensynth> start plant.gsynth --record
[1] Started 'plant.gsynth' (1 groups, 2 flows)
    Output folder: /home/me/GenSynth/OUTPUT_FILES_2026_12_13_10_30_00_sim1
    Recording to: /home/me/GenSynth/recordings/plant_2026-12-13_10-30-00.gsrec
gensynth> stop 1
[1] Stopped 'plant.gsynth' after 00:01:12: 288 messages sent, 0 errors
    Recording saved: /home/me/GenSynth/recordings/plant_2026-12-13_10-30-00.gsrec (288 messages)
gensynth> see ~/GenSynth/recordings/plant_2026-12-13_10-30-00.gsrec
plant_2026-12-13_10-30-00.gsrec (recorded from plant)
+-- 288 messages over 00:01:12: 288 sent, 0 failed, dropped not recorded
+-- Flows
|   +-- "Temperature" (Sensors) -> output "readings", 144 messages
|   `-- "Humidity" (Sensors) -> output "queue", 144 messages
`-- Outputs
    +-- "readings" (file): format=txt; not set: outputDir, fileName
    `-- "queue" (rabbitmq): host=localhost, declareQueue=humidity, password=(not saved: asked on replay); not set: port, username, virtualHost, exchange, exchangeType, exchangeDurable, routingKey
gensynth> replay ~/GenSynth/recordings/plant_2026-12-13_10-30-00.gsrec --speed 10 --repeat 3 --flows Humidity --set queue.declareQueue=test
Password of output 'queue' (password): ****
Replay started 'plant_2026-12-13_10-30-00.gsrec': messages #1 to #288, original pace x10, 3 times
    Sends: sent messages of Humidity (144 a pass)
    Output 'queue': declareQueue = test
    Output folder: /home/me/GenSynth/REPLAY_FILES_2026_12_13_10_32_00
    Type 'replay' to see the progress, 'replay pause' or 'replay stop' to pause or stop it.
```

- `start <file.gsynth> --record [file.gsrec]` records that run (in the `recordings` folder of the
  output folder when no file is given), and `--record-results sent,failed,dropped` chooses the
  messages (by default sent and failed).
- `see <file.gsrec>` shows what a recording holds: its totals, its flows and its outputs with
  their settings, the names that `--flows` and `--set` take.
- `replay <file.gsrec> [options]` sends the messages again, in the background, to the recorded
  outputs. Without options it sends the whole recording once, at the original pace, only the
  messages the outputs accepted (or everything recorded, when they were not), as RERUN does by
  default. The passwords that were not recorded
  are asked in the console, without showing them.
- `replay` shows the progress; `replay pause`, `replay resume` and `replay stop` pause it, go on
  and stop it. Only one replay runs at a time.

| In the app | In the command line |
|---|---|
| **Speed**: **Original pace** ×1 to ×1000, **Max** | `--speed <times>` (`2`, `x10`, `0.5`…) or `--speed max` |
| **Fixed rate** | `--rate <msg/s>` |
| **Range** `#` to `#` | `--from <n>` and `--to <n>` |
| **Repeat**: **Once**, **N times**, **Forever** | `--repeat <n>` or `--repeat forever` (until `replay stop`) |
| **Send**: **Sent**, **Failed**, **Dropped** | `--send sent,failed,dropped` (by default `sent`, or what was recorded when it was not) |
| The ticks of **Flows** | `--flows <name>,<name>` (names with spaces between quotes) |
| The pencil of an output | `--set <output>.<setting>=<value>`, once for each setting: a recorded one or any other field of its connector, as `see` lists them. Passwords are not typed here: they are asked for. |
| Pause and **Stop** | `replay pause`, `replay resume`, `replay stop` |

---

## Command line

The `gensynth` command runs `.gsynth` projects from a terminal, without opening the window. Type
`gensynth` in any folder to open its shell:

```text
$ gensynth
GenSynth 0.7.0 command line. Type 'help' for the list of commands.
gensynth> see plant.gsynth
plant.gsynth
+-- Tick: every 250 ms
`-- Group "Sensors" (parallel, 2 flows)
    +-- Flow "Temperature" -> output "readings" (File Output 1.0.0), every tick
    |   +-- temperature (local, numeric, SINUSOIDAL)
    |   `-- device (global, list, SEQUENTIAL)
    `-- Flow "Humidity" -> output "queue" (RabbitMQ 1.0.0), every 2 ticks
        `-- humidity (local, numeric, RANDOM)
No problems found: it can start.
gensynth> start plant.gsynth
[1] Started 'plant.gsynth' (1 groups, 2 flows)
    Output folder: /home/me/GenSynth/OUTPUT_FILES_2026_11_07_10_30_00_sim1
gensynth> tick 1 100ms
[1] Tick set to 100 ms (was 250 ms)
gensynth> metrics
1 running | CPU 3.1% | RAM 96 MB | NET 1.2 KB/s | 15 msg/s | 2.4K sent | 0 err  (press any key)
gensynth> stop 1
[1] Stopped 'plant.gsynth' after 00:02:41: 2412 messages sent, 0 errors
gensynth> exit
Bye.
```

| Command | What it does |
|---|---|
| `start <file.gsynth>` / `start <id>` | Starts every group of the project. Relative paths start at the current folder; `~` is your user folder; quote paths with spaces. With the id of a stopped simulation, starts that file again. |
| `start <file.gsynth> --record [file.gsrec]` | Also records the run in a file, to replay it (see [Record and replay](#recording-and-replaying-from-the-command-line)). `--record-results` chooses the messages: `sent`, `failed`, `dropped` (by default `sent,failed`). `stop` closes the file and shows where it is. |
| `replay <file.gsrec>` / `replay` / `replay pause` / `replay resume` / `replay stop` | Sends the messages of a recording again, in the background, with the choices of RERUN: `--speed`, `--rate`, `--from`, `--to`, `--repeat`, `--send`, `--flows` and `--set` (see [Record and replay](#recording-and-replaying-from-the-command-line)); without a file, shows its progress; `pause`, `resume` and `stop` act on it. |
| `edit <file.gsynth>` / `edit new` | Opens the project, or a new one, in the GenSynth window to edit it (see below). Not in the [CLI edition](#cli-edition). |
| `see <file.gsynth>` / `see <file.gsrec>` | Shows what a project contains without running it: the tick (and *Groups run: sequential* when the groups run one after another), the groups (with their start delay, if any), their flows with the connector (name and version) and the variables each flow sends, as a tree. Below, it lists the problems that would stop it from starting. With a recording, its totals, flows and outputs. |
| `stop <id>` / `stop all` | Stops that simulation, or every running one, and closes its connectors. |
| `tick <id> [value]` / `tick all [value]` | Without a value, shows the tick of the simulation and the ticks it makes per second. With a value, changes it while it runs, to speed it up or slow it down: `500ms`, `2s`, `1m` (from 1 ms up to 24 hours) or `fast` (as fast as possible). The project file is not changed. |
| `metrics [id]` / `metrics all` | Shows live figures, refreshed every second: without id, one line with the totals of the running simulations and the CPU and memory of the command line; with an id, that simulation (time, messages per second, sent, errors and tick); with `all`, one line per simulation and the totals below. Press any key to go back to the prompt. |
| `list` | Shows the simulations of the session with their status, time, messages per second, messages and errors. |
| `output` / `output <folder>` / `output default` | Without a folder, shows where the next simulations write their files. With a folder (relative to the current folder, `~` or a full path; created if missing), changes it; `default` goes back to the default folder. It is the same setting as **Settings → Save & Storage → Output folder** of the window, so it is kept for the next sessions and used by the window the next time it opens. Running simulations keep their folder. |
| `plugins` | Lists the connectors: id, name, version and whether it is **included** in GenSynth or **imported**. |
| `plugins add <file.jar>` | Imports a connector plugin, as **Import plugin** does in the window: it runs the same checks, shows the plugin (name, version, id and settings) and its warnings, and asks `Install …? [y/N]`. Running simulations are stopped first (it says so before asking), and the next `start` can use the plugin without restarting. |
| `plugins remove <id>` | Removes an imported plugin, after asking. The included connectors (File Output, RabbitMQ) cannot be removed. |
| `clear` | Clears the screen (also `Ctrl + L`). |
| `help` | Lists the commands. |
| `exit` | Stops whatever is still running and closes the shell (also `Ctrl + D`, or `Ctrl + C` on an empty line). |

Press **Tab** to complete what you are typing, as in any terminal:

- `start ` or `see ` + Tab lists the files and folders of the current folder; `start ../` + Tab
  lists the parent folder and `start documents/` + Tab that folder. Folders end in `/` (`\` on
  Windows), so the next Tab goes on inside them, and the names with spaces are quoted for you.
  Hidden files appear once you type the leading dot.
- On the first word, Tab completes the command (a mistyped one, such as `lsit`, is answered with
  the closest command); after `stop`, `tick` or `metrics`, it offers the ids with their file
  names (and `all` where it is accepted); after `start`, also the ids of the stopped simulations;
  after `tick <id>`, `fast`; after `plugins`, `add` and `remove`, then the files (`.jar` in
  green) or the ids of the imported plugins; after `output`, the folders and `default`; after `replay`, the files (`.gsrec` in green), `pause`, `resume` and `stop`, and after its options, `max` (`--speed`), `forever` (`--repeat`) or the results (`--send`).
- The up and down arrows bring back the commands of the session and `Ctrl + C` clears the line
  you are typing.

**Editing a project from the command line:** `edit plant.gsynth` opens it in the GenSynth window,
ready to edit; **Save** writes back to the same file. `edit new` opens a new, empty project. If
the window is already open, the project opens there (asking first if there are unsaved changes);
otherwise a new window starts. The shell stays available while you edit, and closing it (or
pressing `Ctrl + C`) does not close the window. After saving, `start <id>` (or `start <file>`)
runs the changes. On a computer without a graphical display, such as a server reached over SSH,
`edit` explains that the window cannot open there.

**When a project cannot start**, `start` lists every reason found, one per line, with the group
(and flow) it belongs to: variables that refer to each other in a cycle (through formulas,
templates or conditional rules), references to variables that do not exist, invalid variable
configurations, or `.itemN` used on a list that is not a Fixed Subset. For example:

```text
gensynth> start plant.gsynth
Error: 'plant.gsynth' cannot start:
  - Group "Sensors": Variables refer to each other in a cycle: a -> b -> a (through formulas, templates or conditional rules)
  - Group "Alarms": Invalid configuration for variable 'threshold': Numeric range is invalid: min must be <= max
```

Connector problems do not stop the start, as in the window: those flows just do not send, and
`start` shows a warning for each one (connector not installed, invalid settings, or a failed
connection such as a broker that is not running, with the name and version of the connector).
A file that is not valid JSON is reported with the line and column where it breaks.

- Each project file gets an **id** the first time it starts: 1, 2, 3... in start order. It keeps
  it for the whole session: starting it again after `stop` (with `start <file>` or `start <id>`)
  reuses its id, as a new run with its time and counters back at zero. Ids start again from 1
  the next time you open `gensynth`.
- Several projects can run at once, each with its own output folder
  (`OUTPUT_FILES_<date>_sim<id>`), which `start` shows. It is created in the output folder chosen
  with `output` or in the application (**Settings → Save & Storage → Output folder**), or in the
  default one when none was chosen or it cannot be written (`start` then shows a warning). The
  same file cannot run twice at the same time.
- The command line works in any terminal, including the text console of a server: it prints only
  plain characters and uses the 8 standard colors, which turn off on terminals without colors.
  Set the `NO_COLOR` environment variable to turn them off yourself (Tab still works). With the
  input redirected from a file or a pipe, the shell prints plain text and `metrics` prints its
  line once.
- The command line and the application share the plugins folder: a plugin imported in either is
  available in both (an open window loads the ones imported from the terminal the next time it
  starts). The command line never changes the autosave of the application and opens no network
  port, so it can run while the window is open.
- Its log goes to `logs/cli.log` inside the data folder (see
  [Where GenSynth keeps its files](#where-gensynth-keeps-its-files)). Each session is added at
  the end of the file and starts with a `command line started` line, so the errors of a past
  session can still be checked.

### Making `gensynth` available in the terminal

- **Linux (`.deb` / `.rpm`):** nothing to do; the installer adds `/usr/bin/gensynth`.
- **Windows:** nothing to do either; the installer adds the `cli` folder of the installation
  (`C:\Program Files\GenSynth\cli` by default) to the `PATH`, and uninstalling removes it. Open
  a new terminal after installing: the ones already open keep the old `PATH`. Before 0.6.0 this
  was a manual step; if you did it, the extra entry is harmless.

- **macOS:** open GenSynth once from *Applications* (see the first start note above), then link
  the command in Terminal:

  ```bash
  sudo mkdir -p /usr/local/bin
  sudo ln -sf /Applications/GenSynth.app/Contents/MacOS/gensynth-cli /usr/local/bin/gensynth
  ```

### CLI edition

For servers and computers without a desktop, each release also includes the **CLI edition**: only
the `gensynth` command line, without the window and without its embedded browser, so it never
downloads it.

| Your system | Download | `gensynth` in the terminal |
|---|---|---|
| Windows 10/11 (64-bit) | `GenSynth-cli-installer-<version>.msi` | Added by the installer (`C:\Program Files\GenSynth-CLI\cli` on the `PATH`) |
| Ubuntu, Debian… | `GenSynth-cli-installer-<version>.deb` (`sudo apt install ./GenSynth-cli-installer-<version>.deb`) | Added by the installer (`/usr/bin/gensynth`) |
| Fedora, openSUSE, RHEL… | `GenSynth-cli-installer-<version>.rpm` (`sudo dnf install ./GenSynth-cli-installer-<version>.rpm`) | Added by the installer (`/usr/bin/gensynth`) |
| macOS (Apple Silicon) | `GenSynth-cli-installer-<version>.pkg` (the first time, as it is not signed: *System Settings → Privacy & Security → Open Anyway*) | Added by the installer (`/usr/local/bin/gensynth`) |

It works like the command line of the full application, with these differences:

- `edit` is not available, as there is no window to open: it is not listed in `help` or offered by
  Tab, and typing it explains that it needs the full application. `gensynth --version` shows
  `(CLI edition)`.
- It includes the File Output and RabbitMQ connectors. Other connector plugins are installed with
  `plugins add <file.jar>`.
- It keeps its files in the same folders as the full application (see
  [Where GenSynth keeps its files](#where-gensynth-keeps-its-files)), so both editions can be
  installed on the same computer. On Linux, `gensynth` then stays with the full application,
  which also has `edit`, and uninstalling one of them hands the command to the other.

---

## Feedback

The **Feedback** button in the top bar opens a short form, in Spanish, in your web
browser. Its first question asks what you want to do:

- **Report a bug** right away: what happened and how to repeat it. You can attach up to 5
  screenshots.
- **Give your opinion** of the tool after using it for a while.

The form collects your email address, used only to contact you if a bug you reported needs
more detail. It only takes a couple of minutes, and it helps to improve the tool.

---

## Keyboard shortcuts

| Shortcut | Action |
|---|---|
| `Ctrl + S` (`Cmd + S` on macOS) | Save the project. |
| `Ctrl + Z` (`Cmd + Z` on macOS) | Discard the unsaved changes of the selected group, flow or variable. With nothing selected, discards all unsaved changes after asking for confirmation. Inside a text field it works as a normal text undo. |

---

## Limitations

- **GROUP and GLOBAL variables give one value per tick to every flow** and cannot read LOCAL
  variables, so per-device sensors must be LOCAL ([Scopes](#scopes)).
- **Deleting a flow keeps its LOCAL variables in the saved file.** They are no longer used and do
  no harm.
- **The Trend pattern is not available** for Numeric variables.
- **Starting or stopping restarts all generators.** Sequences, drifts and simulated clocks start
  again from their initial values on every START.
- **The description of a variable is not saved** in the project file.
- **Lock group disables all the flows of the group**, and **connector changes apply on the next
  START** (template and pace changes apply live).
- **The Statistics totals carry over between projects** until GenSynth is restarted, as does
  `{{n}}`.

---

## Troubleshooting

| Problem | Solution |
|---|---|
| After updating on Fedora or openSUSE, GenSynth is no longer in the applications menu | GenSynth is still installed (`/opt/gensynth`): the update script of 0.6.0 and earlier removed its menu entry. Add it again with `sudo xdg-desktop-menu install /opt/gensynth/lib/gensynth-GenSynth.desktop && sudo xdg-mime install /opt/gensynth/lib/gensynth-GenSynth-MimeInfo.xml`, then log out and in. Later versions keep it when they update. |
| The window shows *Something went wrong* with a **Reload** button | The interface hit an unexpected error; it is written to the log. Click **Reload**: the project stays in GenSynth, but save it first if you can. |
| A message says *"GenSynth could not open its window and will close"* | The window could not show the embedded browser. The message gives the cause and the path of `desktop.log` (see [Where GenSynth keeps its files](#where-gensynth-keeps-its-files)): send that file when you report the problem. |
| The first start shows *"GenSynth could not set up its embedded browser"* | The embedded browser could not be downloaded. Check your internet connection (and proxy or firewall) and click **Retry**. |
| The logs show *Invalid connector configuration…* when starting a group | A required connector field is empty or invalid; the message says which one. |
| A plugin is rejected as "built for the legacy plugin API" | The plugin was built for another plugin API; it must be rebuilt by its author. |
| Messages are missing, or **dropped** grows | Check the [event loss](#event-loss) of the flow (**Random loss (%)** and the outages). |
| *fails* keeps growing | Check the logs panel (bottom): it shows why the message could not be generated or why the destination rejected it. |
| START shows *Cannot start the simulation: …* and nothing starts | A variable has an invalid configuration (for example an unknown **Time Zone**, or Minimum above Maximum); the message names it. Fix it and click **START** again. |
| START warns about *validation errors or circular dependencies* | A formula, template variable or conditional rule refers to a variable that does not exist, or two variables refer to each other. Fix the red references. |
| RabbitMQ: *Connection refused* | The broker is not running or Host/Port are wrong. Check `docker ps` and that port 5672 is published. |
| RabbitMQ: *ACCESS_REFUSED* with user `guest` | `guest` only works on the same computer as the broker. Create a user in the management UI (Admin → Users, with permissions on the virtual host) and use it. |
| RabbitMQ: *Queue is required* | Fill in **Queue** with the queue that should receive the messages. Projects made before 0.6.0 that only set an exchange need it too. |
| RabbitMQ: *Message not routed to any queue* | With an exchange, no queue is bound to it with that routing key. Leave **Routing key** empty (the queue name is used) or bind the queue in the management UI. |
| RabbitMQ: *PRECONDITION_FAILED – inequivalent arg* | The exchange or the queue already exists with other settings (type, durability). GenSynth declares the queue durable: match **Exchange type** / **Durable exchange**, or delete the old exchange or queue in the management UI. |
| Values look wrong (all devices send the same value, values jump, a placeholder stays as `{{…}}`) | Check the **scope** of the variable (per-device values must be LOCAL; GROUP and GLOBAL give the same value to every flow), the name in the template (a typo leaves the placeholder unchanged) and the Live tab of the flow. |
| START says *GROUP (or GLOBAL) variable '…' depends on '…', which is not …* | A GROUP or GLOBAL variable reads a LOCAL variable (or a GLOBAL one reads a GROUP variable) in a rule, formula, template or inherited list. Make the variable it reads GROUP or GLOBAL, or make the reading variable LOCAL. |
| A variable sends a value that does not match its pattern | Check its **Rules** tab: while a rule matches, the override configuration is used instead. |
| The JSON received is invalid | Text values need quotes (`"{{name}}"`); numbers with prefix, suffix or padding are text too. |
| Saving says *You do not have permission to write in …* | The folder is read-only for your user, like the installation folder (`C:\Program Files\GenSynth`). Save the project in a folder of yours, such as *Documents*. Spaces in the path are not a problem. |
| File Output: *File "…" is already used by another output* | Two outputs write to the same file. Give one of them another name or **File name**, or make their flows send to one [output](#outputs) to write one file together. |
| *The flows of output '…' use different Message Formats* | The flows of a File Output output need one Message Format. Change the format of the flows listed, or send some of them to another output ([Outputs](#outputs)). |
| *Cannot delete '…': it is used by N flows* | Point those flows to another output, then delete the output. |
| *Connector '…' of output '…' is not installed* | The output uses a connector plugin that is not installed on this computer. Import the plugin, or change the connector of the output. |
| I cannot find the generated files | The **Session folder** line at the top of **Logs** shows the folder of the session from the moment you click START; **Open** shows it in your file explorer. By default it is `GenSynth` in your user folder; change it in **Settings → Save & Storage → Output folder**. |
| The terminal says `gensynth` is not found | On Windows and macOS, follow [Making `gensynth` available in the terminal](#making-gensynth-available-in-the-terminal) and open a new terminal. |

Problems when building from source are covered in [CONTRIBUTING.md](CONTRIBUTING.md#troubleshooting).
