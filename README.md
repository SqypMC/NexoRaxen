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

## Supported
Items (name, lore, enchants, durability, stack size, custom model data), generated and custom models, bows, crossbows,
shields/blocking and fishing rod models, note block custom blocks, basic furniture, glyphs / font images, chat emojis,
sounds, templates / variants, raw asset and zip merging.

## Armor (1.1)
- Worn textures for armor and elytra: Nexo `CustomArmor` or `<set>_armor_layer_1.png` / `_2.png`, Oraxen
  `components.equippable`, ItemsAdder `equipments` and `armors_rendering`.
- Name Nexo and Oraxen pieces `<set>_helmet`, `<set>_chestplate`, `<set>_leggings`, `<set>_boots`.
- Hats and attribute modifiers.

## Recipes (1.1)
Shaped, shapeless, furnace, blasting, smoking, campfire, stonecutting and smithing.

| Format | Where |
|---|---|
| Nexo | `nexo/recipes/<type>/*.yml` |
| Oraxen | `oraxen/recipes/<type>.yml` |
| ItemsAdder | `recipes:` in a content config |

- Custom ingredients must be unused: a damaged, enchanted or renamed one does not match. Smithing base items may be
  worn or enchanted, except with the netherite upgrade or trim templates.
- A recipe that cannot be reproduced exactly is skipped with a console warning, never made cheaper.

## Item browser (1.2)
`/nr` (or `/NexoRaxen`) opens a menu of every custom item: click for one, shift-click for a stack. The bottom row
filters by format and has buttons for menus, HUDs, info, reload, resending the pack and the self-test.

## GUIs (1.2)
- **Textured menus:** make the background a glyph and put it in the title: `<shift:-8><glyph:my_menu>`.
- **Your own menus:** `guis/*.yml`, opened with `/nr menu <name>`. Button commands can start with `console:`,
  `player:`, `message:` or `open:`. Players need `nexoraxen.menu.<name>` unless the menu has `public: true`.
- **Menus from other plugins:** `<shift:..>`, `<glyph:..>`, `:offset_..:` and ItemsAdder `:image:` tags in
  inventory titles are replaced.
- **PlaceholderAPI:** `%nexoraxen_<glyph>%`, `%nexoraxen_shift_-8%`, plus `%nexo_..%`, `%oraxen_..%`, `%img_..%` and
  `%iaplayerstat_..%` when those plugins are not installed. Put `&f` before a glyph in a title.

## HUDs
- `huds/*.yml`: text on the action bar or a boss bar, with glyphs, shifts and placeholders.
- Oraxen `oraxen/hud.yml`.
- ItemsAdder `huds:` of type `FRAMES` and `STATUS`, drawn on the action bar as ItemsAdder does, so `y_position` values
  land where they did before. Change values with `/nr stat <player> <name> <set|add> <value>`.
- ItemsAdder `value.triggers`: `generic_over_time`, `biome_over_time` (with sky light), `food_level_change`,
  `player_respawn`, and at the minimum value `damage_player` and `potion_effect`.
- Players toggle HUDs with `/nr hud`, except HUDs with triggers, which only an admin can switch off.
- While a HUD is on screen it overwrites other plugins' action bar messages.
- `hide_bar: true` on your own boss bar HUD hides the empty track of its `color` (default white). Other bars of
  that colour keep their filled part.

## Commands
| Command | Who |
|---|---|
| `/nr`, `/nr items` | admin |
| `/nr menu <name> [player]` | menu permission |
| `/nr hud [name] [on\|off]` | everyone |
| `/nr give`, `list`, `pack`, `stat`, `reload`, `info`, `selftest` | admin |

Admin means `nexoraxen.admin` (ops have it).

## Not supported (yet)
Popup and compass HUDs, mob armor, saddles, dyeable or animated armor,
brewing and anvil recipes, armor trim recipes, stacked ingredients in shaped recipes, `preserve`, string/chorus
blocks, furniture barriers, seats and lights, block hardness and custom drop tables, custom mobs, jukebox songs.

Blocks and items already made by Nexo, Oraxen or ItemsAdder are not converted: NexoRaxen assigns its own note block
states (saved in `data.yml`, keep that file).
