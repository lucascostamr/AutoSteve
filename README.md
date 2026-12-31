# Minecraft MCP

Lets an AI model play Minecraft as your own character, over MCP. You hand over control and take it back at any time.

    Claude Code --stdio--> server/server.ts --Unix socket--> Fabric mod --> your player (walking by Baritone)

Minecraft Java 26.3, Fabric, Linux. Use it in singleplayer or on your own server: many public servers ban automation.

## Install

1. `make build`
2. Install Fabric Loader 0.20.1+ for Minecraft 26.3.
3. Put these in the `mods` folder: `build/libs/minecraft-mcp-0.1.0.jar`, `libs/baritone-api-fabric-1.20.0.jar`,
   and Fabric API for 26.3.
4. Run `claude` in this folder: `.mcp.json` connects it to the game (Node 24+). No other folder gets the tools.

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

None at first. In the game, type `/mcpkeys allow <id>` (Tab completes it), `/mcpkeys deny <id>` or `/mcpkeys list`.
Moving, chat, commands and the K key can never be approved. Approvals are saved in
`config/minecraft-mcp-keys.txt`. A key does whatever the game or mod bound to it, so approve with that in mind.

## Fair play

`look` casts lines of sight from your character's eyes; `find` and `mine` only know what those reached. Things to know:

- Sight passes through water, glass, bars and things you can walk through. Everything else hides what is behind it.
- The rays form a grid, so a thin or distant block can be missed until looked at again from closer.
- Looking in another direction, or `around`, does not turn your character on screen.
- Route planning (Baritone) still reads loaded terrain, so a path may use a cave that was never seen.

## Develop

Everything runs in a container: `make test` (server test, then a real game client on a virtual display), `make build`.
The log of the last game test is `build/client-test.log`.

- The socket is `$XDG_RUNTIME_DIR/minecraft-mcp.sock`. That directory is private to your user, so there is no token.
- Known issue: Baritone 1.20.0 keeps threads alive, so Minecraft can linger for about 15 seconds after quitting and
  then write a crash report. This happens after the world is saved.
