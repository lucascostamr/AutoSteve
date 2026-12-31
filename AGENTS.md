# Minecraft MCP

See README.md for the architecture and commands (`make test`, `make build`; never run Gradle or npm on the host).

- `Tools` is the only way in for the model and refuses anything it does not list.
- All game state is read and changed on the client thread. Calls arrive through the queue in `Tools`.
- The model must never learn about blocks the player could not see. This also applies to error messages.
- No tools for chat, commands, scripts or world editing.
- Test through the MCP tools, in `src/gametest`. Design and research: `../minecraft-mcp-research/README.md`.
