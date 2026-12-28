# NexoRaxen

One Paper / Folia plugin (1.21.4+) that reads **Nexo**, **Oraxen** and **ItemsAdder** configs, builds a resource pack,
hosts it and sends it to players.

## Setup
1. Put the jar in `plugins/` and start the server once.
2. In `config/paper-global.yml` set `block-updates.disable-noteblock-updates: true` (needed for custom blocks), then restart.
3. Open TCP port `8163` (or change `pack.port`). If players don't get the pack, set `pack.public-url`.
4. Add content, then run `/nr reload`.

## Where content goes
| Format | Folder inside `plugins/NexoRaxen/` |
|---|---|
| Nexo | `nexo/items`, `nexo/glyphs`, `nexo/sounds.yml`, `nexo/pack` |
| Oraxen | `oraxen/items`, `oraxen/glyphs`, `oraxen/sound.yml`, `oraxen/pack` |
| ItemsAdder | `itemsadder/contents/<pack>/` |
| Ready-made packs | `external_packs/` (zip or folder with `assets/`) |

Existing `plugins/Nexo`, `plugins/Oraxen` and `plugins/ItemsAdder` folders are also read when those plugins are not installed.

## Commands (permission `nexoraxen.admin`)
`/nr info | reload | give <player> <item> [amount] | list | pack [player] | selftest`

## Supported
Items (name, lore, enchants, durability, stack size, custom model data), generated and custom models, bows, crossbows,
shields/blocking and fishing rod models, note block custom blocks, basic furniture, glyphs / font images, chat emojis,
sounds, templates / variants, raw asset and zip merging.

## Not supported (yet)
Custom armor, recipes, HUDs and GUIs, string/chorus blocks, furniture barriers, seats and lights, block hardness and
custom drop tables, custom mobs, jukebox songs. These settings are ignored.

Blocks already placed by Nexo, Oraxen or ItemsAdder are not converted: NexoRaxen assigns its own note block states
(saved in `data.yml`, keep that file).
