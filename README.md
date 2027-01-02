# AutoSteve

Lets an AI model play Minecraft as your own character, over MCP. You hand over control and take it back at any time.

    Claude Code --HTTP, on your computer only--> AutoSteve mod --> your player (walking by Baritone)

Minecraft Java 1.21.1, Fabric, on Windows, macOS or Linux (tested on Linux). Use it in singleplayer or on your own
server: many public servers ban automation.

**NOT AN OFFICIAL MINECRAFT MOD. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

## Install

1. Install Fabric Loader 0.20.1+ for Minecraft 1.21.1.
2. Put `autosteve-0.1.1+1.21.1.jar` and Fabric API for 1.21.1 in the `mods` folder. Baritone is inside the AutoSteve jar; if you already have it as a separate mod, it must be the 1.11 "api" jar.
3. Join a world and type one of these. It turns the server on and copies what your AI app needs:

| Command | Copies | For |
|---|---|---|
| `/autosteve on` | MCP settings with a local web address (`"type": "http"`) | apps that connect to a web address; if yours rejects it, use `stdio` |
| `/autosteve on claude` | a `claude mcp add` command | Claude Code |
| `/autosteve on stdio` | MCP settings that start a small relay, using the game's own Java | apps that start a program, such as Cline |

4. Paste it into your app (for Claude Code, into a terminal in the folder where you want the tools). You do this once.

Any model that is good at using tools should work, through an app that supports MCP. The server tells the model how to
use it, so no special prompt is needed.

`/autosteve off` closes the connection again. The game remembers the setting.

## Play

Join a world and press **K** to hand over control. It starts with you, and goes back to you when you leave the world.
Press **K**, or walk or jump yourself, to take over; the model then has to wait until you press **K** again.
While the model is in control, the game keeps running when you switch to another window. The menu (Esc) still pauses
singleplayer. Close any open screen before taking over: keys do not reach the mod while one is open.

| Tool | Does | Needs control |
|---|---|---|
| `status` | position, health, food, armor, held item, time of day, air, nearby threats, who is in control, current action | |
| `look` | blocks and creatures in the line of sight; nothing hidden, out of view or unlit | |
| `find` | searches the blocks seen earlier | |
| `mods`, `keys` | installed mods; controls with the key set for each | |
| `inventory`, `item_info` | carried items and their tooltips | |
| `screen` | the open menu: title, buttons, items | |
| `go_to` | walks to a block; digs only with `allow_digging` | yes |
| `mine` | breaks blocks it has seen and picks up the drops | yes |
| `craft` | crafts an unlocked recipe, walking to a seen crafting table if needed | yes |
| `place` | builds: blocks, torches, seeds, next to blocks it has seen | yes |
| `use` | right-clicks a seen block or creature: chests, furnaces, doors, beds, tools, buckets | yes |
| `use_item` | eats and drinks | yes |
| `attack` | fights a creature in sight and picks up the drops; never players | yes |
| `move_item` | moves or drops stacks, in the inventory or an open chest or furnace | yes |
| `respawn` | comes back after dying | yes |
| `press_key` | presses one approved control | yes |
| `screenshot` | a picture of the open menu, for menus that cannot be read as text | |
| `click` | clicks in the open menu, such as a move in a Cobblemon battle. Not in chat, books, confirmations or the game's own menus | yes |
| `close_screen` | closes the open menu, except the game menu | yes |
| `stop` | ends the current action | |

Long actions end on completion, damage or takeover, and answer "still working" after 50 seconds. A fight goes on
through damage, until health is down to 6.

## Reflexes

While the model is in control, the mod does two things without being asked, because the model takes seconds to react:
it strikes a hostile mob that is within reach (not endermen, zombified piglins or other mobs that only fight back), and
when air runs low it drops what it is doing and surfaces, then stays afloat until the next action.
`status` and every action's reply list hostile mobs within 12 blocks that are in line of sight, even behind you.

## Keys the AI may press

None at first. In the game, type `/autosteve allow <id>` (Tab completes it), `/autosteve deny <id>` or `/autosteve list`.
Moving, chat, commands and the K key can never be approved. Approvals are saved in
`config/autosteve-keys.txt`. A key does whatever the game or mod bound to it, so approve with that in mind.

## Fair play

With a bow, `attack` aims by itself, and holds fire if someone else could be hit. Crossbows are not supported.

`mine` may move a tool from your backpack to your hand, swapping places with what you held.

`look` casts lines of sight from your character's eyes; `find` and `mine` only know what those reached. Things to know:

- Sight passes through water, glass, bars and things you can walk through. Everything else hides what is behind it.
- The rays form a grid, so a thin or distant block can be missed until looked at again from closer.
- Looking in another direction, or `around`, does not turn your character on screen.
- Route planning (Baritone) still reads loaded terrain, so a path may use a cave that was never seen.

## Privacy and security

- Off until you type `/autosteve on`. While off, nothing can connect.
- It only listens on `127.0.0.1` (this computer), only answers callers with your secret token, and refuses web pages.
- While it is on, the connected AI can read what your character can see, your inventory, mods and controls, even before
  you press K. What it reads goes to whoever runs that AI (with Claude Code, Anthropic). Acting needs K.
- The `claude mcp add` command contains the token, so it stays in your shell history, and other users of this computer
  can see it while the command runs.
- The token is in `config/autosteve.json`. Delete that file to get a new one; change `port` there if 25599 is taken.

## Develop

Everything runs in a container: `make test` (a real game client on a virtual display), `make build`.
The log of the last game test is `build/client-test.log`. Tool descriptions are in
`src/main/resources/assets/autosteve/tools.json`.

- Known issue: Baritone 1.11.2 keeps threads alive, so Minecraft can linger for about 15 seconds after quitting and
  then write a crash report. This happens after the world is saved.

## License

MIT. The jar includes [Baritone](https://github.com/cabaletta/baritone), unmodified, under the LGPL-3.0.
