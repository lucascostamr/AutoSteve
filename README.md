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

| Tool | Does |
|---|---|
| `status` | position, health, food, dimension, who is in control, current action |
| `go_to` | walks to a block; ends on arrival, damage, no route, or takeover. Digs only with `allow_digging` |
| `stop` | ends the walk |

## Develop

Everything runs in a container: `make test` (server test, then a real game client on a virtual display), `make build`.
The log of the last game test is `build/client-test.log`.

- The socket is `$XDG_RUNTIME_DIR/minecraft-mcp.sock`. That directory is private to your user, so there is no token.
- Known issue: Baritone 1.20.0 keeps threads alive, so Minecraft can linger for about 15 seconds after quitting and
  then write a crash report. This happens after the world is saved.
