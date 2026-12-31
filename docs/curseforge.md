# CurseForge listing

**Name:** AutoSteve
**Summary:** Let an AI play as your own character, over MCP. You stay in control.
**Game version / loader:** 1.21.1, Fabric. Client side.
**License:** MIT. **Source:** https://github.com/lucascostamr/AutoSteve
**Relations:** Fabric API (required dependency). Baritone 1.11.2 is included in the jar (LGPL-3.0).

## Description

AutoSteve lets an AI assistant, through any app that supports MCP, play Minecraft **as you**: walk, mine, build, craft, use chests and
furnaces, eat, shoot a bow and fight monsters. Press **K** to hand over control; move or press K to take it back.

**Fair play:** the AI only knows the blocks your character has had in sight. No X-ray. It never attacks players.

**Setup**
1. Install Fabric API and this mod.
2. In a world, type `/autosteve on` (apps that connect to a web address), `/autosteve on claude` (Claude Code) or `/autosteve on stdio`
   (apps that start a program, such as Cline).
3. Paste what was copied into your AI app. You do this once.

You need your own AI client and account. The AI thinks for a few seconds between actions.

**Data:** off until you turn it on. It listens only on your own computer and needs a secret token. While it is on, what
the AI reads (what your character sees, inventory, installed mods, controls) is sent to the provider of the AI you
connect. The mod itself sends nothing anywhere.

**Automation:** use it in singleplayer or on servers that allow it. Many public servers ban automation.

**NOT AN OFFICIAL MINECRAFT MOD. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

## File changelog (0.1.0)

First release.

## Still needed from you

- Logo: `docs/logo.png` (512x512), ready to upload.
- Real screenshots or your video for the gallery.
- Creating the CurseForge account and project, and uploading `build/libs/autosteve-0.1.0+1.21.1.jar`.
