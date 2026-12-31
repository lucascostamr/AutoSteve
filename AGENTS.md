# AutoSteve

See README.md for the architecture and commands (`make test`, `make build`; never run Gradle or npm on the host).

- `McpServer` speaks MCP; `tools.json` describes the tools and `Tools` runs them.
- `Tools` is the only way in for the model and refuses anything it does not list.
- All game state is read and changed on the client thread. Calls arrive through the queue in `Tools`.
- The model must never learn about blocks the player could not see. This also applies to error messages.
- No tools for chat, commands, scripts or world editing.
- Text written by people (names, menu text) is returned in fields ending in `_untrusted`.
- Keys are pressed only if the user approved them in the game.
- Game tests: one suite per feature in `src/gametest`. `scripts/check.sh` runs them with short output.
- Test through the MCP tools, in `src/gametest`. Design and research: `../minecraft-mcp-research/README.md`.
