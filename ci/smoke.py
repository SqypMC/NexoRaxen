"""Boots a real Paper or Folia server with NexoRaxen and fixtures from all three formats."""
import io, json, os, re, shutil, struct, subprocess, sys, threading, time, urllib.request, zipfile, zlib, glob

project, version = sys.argv[1], sys.argv[2]
run_bot = len(sys.argv) > 3 and sys.argv[3] == "true"
UA = {"User-Agent": "NexoRaxen-CI/1.0 (https://github.com/SqypMC/NexoRaxen)"}
ROOT = os.getcwd()
RUN = os.path.join(ROOT, "run")


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=180).read()


def download_server():
    api = f"https://fill.papermc.io/v3/projects/{project}"
    if version == "latest":
        found = [v for group in json.loads(get(api))["versions"].values() for v in group
                 if re.fullmatch(r"\d+(\.\d+)+", v)]
        candidates = sorted(found, key=lambda v: tuple(map(int, v.split("."))), reverse=True)
    else:
        candidates = [version]
    for v in candidates:
        try:
            build = json.loads(get(f"{api}/versions/{v}/builds/latest"))
            url = build["downloads"]["server:default"]["url"]
            print(f"SERVER {project} {v} build {build['id']} channel {build.get('channel')}", flush=True)
            open(os.path.join(RUN, "server.jar"), "wb").write(get(url))
            return
        except Exception as e:
            print(f"no build for {v}: {e}", flush=True)
    sys.exit("no server build found")


def put(path, data):
    path = os.path.join(RUN, path)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data.encode() if isinstance(data, str) else data)


def png(color):
    raw = b"".join(b"\x00" + bytes(color) * 16 for _ in range(16))
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def fixtures():
    red = png((200, 40, 40, 255))
    n = "plugins/NexoRaxen/nexo/"
    put(n + "items/items.yml", """
base_template:
  template: true
  material: PAPER
  lore: ["<gray>From template <item_id>"]
  Pack:
    parent_model: item/generated
    texture: custom/ruby.png
tmpl_child:
  template: base_template
  itemname: "<red>Child"
ruby:
  itemname: "<gradient:#ff0000:#ff8800>Ruby <glyph:nexo_smile>"
  material: PAPER
  lore: ["&7Legacy colour line"]
  Pack:
    texture: custom/ruby
    custom_model_data: 1001
ruby_sword:
  itemname: Ruby Sword
  material: DIAMOND_SWORD
  Enchantments: {sharpness: 3}
  Mechanics: {durability: {value: 500}}
  Pack:
    parent_model: item/handheld
    texture: custom/ruby
nexo_block:
  itemname: Nexo Block
  material: PAPER
  Pack:
    parent_model: block/cube_all
    texture: custom/ruby
  Mechanics:
    custom_block:
      type: NOTEBLOCK
      custom_variation: 7
nexo_bow:
  itemname: Nexo Bow
  material: BOW
  Pack:
    parent_model: item/bow
    texture: custom/ruby
    pulling_textures: [custom/ruby, custom/ruby, custom/ruby]
chair:
  itemname: Chair
  material: PAPER
  Pack:
    model: default/chair
  Mechanics:
    furniture:
      properties: {scale: "1,1,1"}
""")
    put(n + "pack/textures/custom/ruby.png", red)
    put(n + "pack/textures/custom/wood.png", red)
    put(n + "pack/models/default/chair.json", json.dumps({
        "textures": {"all": "custom/wood", "particle": "custom/wood"},
        "elements": [{"from": [2, 0, 2], "to": [14, 8, 14],
                      "faces": {f: {"texture": "#all"} for f in ["north", "south", "east", "west", "up", "down"]}}]}))
    put(n + "glyphs/g.yml", """
nexo_smile:
  texture: custom/ruby
  ascent: 8
  height: 9
  placeholders: [":nrsmile:"]
""")
    put(n + "sounds.yml", """
sounds:
  - id: nexo:ding
    sound: ding.ogg
    subtitle: Ding
""")
    put(n + "pack/sounds/ding.ogg", b"OggS")

    o = "plugins/NexoRaxen/oraxen/"
    put(o + "items/oraxen.yml", """
amethyst_ore:
  displayname: "&dAmethyst Ore"
  material: PAPER
  pack:
    generate_model: true
    parent_model: block/cube_all
    textures:
      - default/amethyst_ore.png
  mechanics:
    block:
      type: FULL
      custom-variation: 1
table:
  name: <gray>Table
  material: PAPER
  pack:
    generate_model: false
    model: default/table
  mechanics:
    furniture:
      type: DISPLAY_ENTITY
oraxen_sword:
  displayname: Sword
  material: IRON_SWORD
  pack:
    generate_model: true
    parent_model: item/handheld
    textures: [default/amethyst_ore]
""")
    put(o + "pack/textures/default/amethyst_ore.png", png((120, 60, 200, 255)))
    put(o + "pack/models/default/table.json", json.dumps({
        "parent": "block/cube_all", "textures": {"all": "default/amethyst_ore"}}))
    put(o + "glyphs/chat.yml", """
oraxen_heart:
  texture: default/amethyst_ore
  ascent: 8
  height: 8
  code: 42100
  chat:
    placeholders: ["<3"]
""")
    put(o + "sound.yml", """
sounds:
  - id: oraxen:welcome
    sound: welcome
""")
    put(o + "pack/sounds/welcome.ogg", b"OggS")

    ia = "plugins/NexoRaxen/itemsadder/contents/myitems/"
    put(ia + "configs/items.yml", """
info:
  namespace: myitems
items:
  ruby:
    display_name: display-name-ruby
    resource:
      material: PAPER
      generate: true
      textures: [item/ruby.png]
  ruby_block:
    name: Ruby Block
    resource:
      generate: true
      textures: [item/ruby.png]
    specific_properties:
      block:
        placed_model:
          type: REAL_NOTE
  lamp:
    name: Lamp
    graphics:
      texture: lamps/lamp
    behaviours:
      furniture: {}
font_images:
  iasmile:
    path: item/ruby.png
    scale_ratio: 9
    y_position: 8
sounds:
  pop:
    path: pop
""")
    put(ia + "configs/_dictionaries/en.yml", """
info: {namespace: myitems, dictionary-lang: en}
dictionary:
  display-name-ruby: "&cRuby from ItemsAdder"
""")
    put(ia + "textures/item/ruby.png", red)
    put(ia + "textures/lamps/lamp.png", red)
    put(ia + "sounds/pop.ogg", b"OggS")
    armor_and_recipes(red)
    huds_and_menus(red)


def huds_and_menus(red):
    p = "plugins/NexoRaxen/"
    put(p + "nexo/glyphs/gui.yml", """
shop_bg:
  texture: custom/ruby
  ascent: 13
  height: 16
""")
    put(p + "guis/shop.yml", """
shop:
  title: "<shift:-8><glyph:shop_bg><shift:-10>Shop"
  rows: 1
  items:
    "4":
      item: ruby
      name: "<red>Buy a diamond"
      commands: ["console: give %player% diamond 1"]
      close: true
""")
    for example in ["guis/example.yml", "huds/example.yml"]:
        with open(os.path.join(ROOT, "src/main/resources", example), encoding="utf-8") as f:
            put(p + example, f.read())
    put(p + "huds/test.yml", """
status:
  type: actionbar
  text: "HP %health% <glyph:nexo_smile><shift:-4>"
  update_ticks: 10
top:
  type: bossbar
  hide_bar: true
  color: yellow
  text: "Top"
  enabled_by_default: false
""")
    put(p + "oraxen/hud.yml", """
update_time_in_ticks: 20
huds:
  coins:
    display_text: "<shift:20>Coins %nexoraxen_stat_coins%"
    enabled_by_default: false
""")
    ia = p + "itemsadder/contents/myitems/"
    put(ia + "configs/huds.yml", """
info:
  namespace: myitems
huds:
  example_hud:
    enabled: true
    show: {auto: true, creative: true}
    type: FRAMES
    x_position_pixels: 120
    value: {player_stat_name: example_stat, start: 0, min: 0, max: 1}
    images:
      frames: [myitems:frame_0, myitems:frame_1]
  thirst_bar:
    enabled: true
    show: {auto: true, creative: true}
    type: STATUS
    x_position_pixels: 10
    direction: LEFT
    value: {player_stat_name: thirst, start: 10, min: 0, max: 10}
    images:
      positive: myitems:thirst_pos
      half: myitems:thirst_half
      negative: myitems:thirst_neg
  energy:
    enabled: true
    show: {auto: false}
    type: STATUS
    x_position_pixels: -91
    value:
      player_stat_name: energy
      start: 10
      min: 0
      max: 10
      triggers:
        decrement:
          generic_over_time_dark_only:
            min_sky_light: 0
            max_sky_light: 3
            every_ticks: 20
            amount: 1
          biome_over_time_plains:
            biome: PLAINS
            min_sky_light: 0
            max_sky_light: 15
            every_ticks: 40
            amount: 0.5
          food_level_change:
            amount: 5
        increment:
          player_respawn:
            amount: 10
        on_min_value:
          potion_effect:
            every_ticks: 20
            type: SLOW
            amplifier: 1
            duration: 100
    images:
      positive: myitems:thirst_pos
      negative: myitems:thirst_neg
font_images:
  frame_0: {path: hud/a.png, y_position: -15}
  frame_1: {path: hud/b.png, y_position: -15}
  thirst_pos: {path: hud/a.png, y_position: -15}
  thirst_half: {path: hud/b.png, y_position: -15}
  thirst_neg: {path: hud/c.png, y_position: -15}
""")
    for name in ["a", "b", "c"]:
        put(ia + f"textures/hud/{name}.png", red)


def download_papi():
    loader = "folia" if project == "folia" else "paper"
    url = ("https://api.modrinth.com/v2/project/placeholderapi/version?loaders=%5B%22" + loader
           + "%22%5D&game_versions=%5B%22" + version + "%22%5D")
    found = json.loads(get(url))
    put("plugins/PlaceholderAPI.jar", get(found[0]["files"][0]["url"]))
    print("PAPI", found[0]["version_number"], flush=True)


def armor_and_recipes(red):
    n = "plugins/NexoRaxen/nexo/"
    pieces = ""
    for piece, material in [("helmet", "PAPER"), ("chestplate", "IRON_CHESTPLATE"), ("leggings", "PAPER"), ("boots", "PAPER")]:
        pieces += f"""
ruby_{piece}:
  itemname: Ruby {piece}
  material: {material}
  Pack:
    texture: custom/ruby
"""
        if piece == "chestplate":
            pieces += "  AttributeModifiers:\n    - {attribute: ARMOR, amount: 8, operation: 0, slot: CHEST}\n"
    put(n + "items/armor.yml", pieces + """
sky_elytra:
  itemname: Sky Elytra
  material: ELYTRA
  Pack:
    texture: custom/ruby
  CustomArmor:
    id: sky_elytra
    elytra: custom/ruby
fake_log:
  itemname: Fake Log
  material: OAK_LOG
  Pack:
    texture: custom/ruby
fake_pumpkin:
  itemname: Fake Pumpkin
  material: PUMPKIN
  Pack:
    texture: custom/ruby
""")
    put(n + "pack/textures/custom/ruby_armor_layer_1.png", red)
    put(n + "pack/textures/custom/ruby_armor_layer_2.png", red)
    put(n + "recipes/shaped/a.yml", """
ruby_sword_2x2:
  result: {nexo_item: ruby_sword}
  shape: ["R", "S"]
  ingredients:
    R: {nexo_item: ruby}
    S: {minecraft_type: STICK}
""")
    put(n + "recipes/shapeless/a.yml", """
ruby_helmet_mix:
  result: {nexo_item: ruby_helmet}
  ingredients:
    A: {nexo_item: ruby, amount: 3}
    B: {tag: "minecraft:planks"}
burn_log:
  result: {nexo_item: ruby}
  ingredients:
    A: {nexo_item: fake_log}
""")
    put(n + "recipes/furnace/a.yml", """
smelt:
  input: {nexo_item: ruby}
  result: {minecraft_type: REDSTONE}
  cookingTime: 100
  experience: 1
""")
    put(n + "recipes/stonecutting/a.yml", """
cut:
  input: {nexo_item: nexo_block}
  result: {nexo_item: ruby, amount: 4}
""")
    put(n + "recipes/smithing/a.yml", """
upgrade:
  template: {minecraft_type: DIAMOND}
  base: {nexo_item: ruby_chestplate}
  addition: {minecraft_type: EMERALD}
  result: {nexo_item: emerald_chestplate}
""")

    o = "plugins/NexoRaxen/oraxen/"
    put(o + "items/armor.yml", """
emerald_chestplate:
  itemname: Emerald Chestplate
  material: PAPER
  components:
    max_stack_size: 1
    durability: {value: 600}
    equippable: {slot: CHEST, model: "oraxen:emerald"}
  AttributeModifiers:
    - {attribute: MAX_HEALTH, amount: 3, operation: 0, slot: CHEST}
    - {attribute: ARMOR_TOUGHNESS, amount: 2, operation: 0, slot: CHEST}
  pack:
    generate_model: true
    parent_model: item/generated
    textures: [default/amethyst_ore]
""")
    put(o + "pack/textures/default/armors/emerald_armor_layer_1.png", red)
    put(o + "pack/textures/default/armors/emerald_armor_layer_2.png", red)
    put(o + "recipes/shaped.yml", """
table_craft:
  result: {oraxen-item: table}
  shape: ["PP", "PP"]
  ingredients:
    P: {oraxen-item: amethyst_ore}
""")
    put(o + "recipes/shapeless.yml", """
sword:
  result: {oraxen_item: oraxen_sword}
  ingredients:
    A: {oraxen_item: amethyst_ore, amount: 2}
    B: {minecraft_type: STICK}
""")
    put(o + "recipes/furnace.yml", """
amethyst:
  experience: 5
  cooking-time: 200
  result: {minecraft-type: AMETHYST_SHARD}
  input: {oraxen-item: amethyst_ore}
""")

    ia = "plugins/NexoRaxen/itemsadder/contents/myitems/"
    put(ia + "configs/armor.yml", """
info:
  namespace: myitems
equipments:
  jade:
    type: armor
    layer_1: armor/jade_layer_1
    layer_2: armor/jade_layer_2
armors_rendering:
  old:
    layer_1: armor/old_layer_1
    layer_2: armor/old_layer_2
items:
  jade_helmet:
    name: Jade Helmet
    material: IRON_HELMET
    graphics:
      texture: item/ruby
    equipment:
      id: myitems:jade
      slot_attribute_modifiers:
        armor: 3
        knockbackResistance: 0.1
  old_chest:
    name: Old Chestplate
    resource:
      material: LEATHER_CHESTPLATE
      generate: true
      textures: [item/ruby]
    specific_properties:
      armor:
        slot: chest
        custom_armor: old
""")
    for layer in ["jade_layer_1", "jade_layer_2", "old_layer_1", "old_layer_2"]:
        put(ia + f"textures/armor/{layer}.png", red)
    put(ia + "configs/recipes.yml", """
info:
  namespace: myitems
recipes:
  crafting_table:
    jade_helmet:
      pattern: ["XXX", "X X"]
      ingredients: {X: EMERALD}
      result: {item: "myitems:jade_helmet", amount: 1}
    ruby_mix:
      shapeless: true
      ingredients:
        A: myitems:ruby
        B: EMERALD
      result: {item: ruby_block}
  cooking:
    ruby_cook:
      ingredient: {item: "myitems:ruby"}
      machines: [FURNACE, BLAST_FURNACE]
      result: {item: REDSTONE, amount: 2}
      exp: 1
      cook_time: 100
  stonecutter:
    cut:
      ingredient: {item: "myitems:ruby_block"}
      result: {item: "myitems:ruby", amount: 4}
  smithing:
    upg:
      template: DIAMOND
      base: myitems:jade_helmet
      addition: GOLD_INGOT
      result: {item: "myitems:old_chest"}
""")


def server_files():
    put("eula.txt", "eula=true\n")
    put("server.properties", "online-mode=false\nenforce-secure-profile=false\nlevel-type=minecraft\\:flat\n"
        "server-port=25565\nspawn-protection=0\ngenerate-structures=false\nview-distance=4\n"
        "simulation-distance=4\nmax-players=5\nspawn-monsters=false\n")
    put("config/paper-global.yml", "block-updates:\n  disable-noteblock-updates: true\n")
    os.makedirs(os.path.join(RUN, "plugins"), exist_ok=True)
    shutil.copy(glob.glob(os.path.join(ROOT, "jar", "*.jar"))[0], os.path.join(RUN, "plugins", "NexoRaxen.jar"))


lines = []


def wait_for(pattern, timeout, start=0):
    end = time.time() + timeout
    while time.time() < end:
        for line in lines[start:]:
            m = re.search(pattern, line)
            if m:
                return m
        if server.poll() is not None:
            break
        time.sleep(0.5)
    sys.exit(f"FAILED waiting for {pattern}")


def send(command):
    server.stdin.write(command + "\n")
    server.stdin.flush()


def selftest(mark):
    found = wait_for(r"Selftest (passed|failed).*", 60, mark)
    assert found.group(0).startswith("Selftest passed: 22 items, 8 armor, 15 recipes, 7 huds, 2 menus"), found.group(0)


def validate(data):
    z = zipfile.ZipFile(io.BytesIO(data))
    names = set(z.namelist())
    need = ["pack.mcmeta", "assets/minecraft/blockstates/note_block.json", "assets/minecraft/font/default.json",
            "assets/nexoraxen/items/ruby.json", "assets/nexoraxen/items/myitems/ruby.json",
            "assets/nexoraxen/items/nexo_bow.json", "assets/nexoraxen/items/amethyst_ore.json",
            "assets/nexoraxen/items/chair.json", "assets/nexoraxen/items/table.json",
            "assets/nexoraxen/items/myitems/lamp.json", "assets/nexo/sounds.json", "assets/oraxen/sounds.json",
            "assets/myitems/sounds.json"]
    missing = [p for p in need if p not in names]
    assert not missing, f"missing from pack: {missing}"

    def file(ref, folder, ext):
        ns, p = ref.split(":", 1) if ":" in ref else ("minecraft", ref)
        return f"assets/{ns}/{folder}/{p}{ext}", ns, p

    def vanilla_model(ref):
        _, ns, p = file(ref, "models", ".json")
        return ns == "minecraft" and p.startswith(("item/", "block/"))

    for name in names:
        if "/models/" in name and name.endswith(".json"):
            atlases = set()
            for ref in json.loads(z.read(name)).get("textures", {}).values():
                if ref.startswith("#"):
                    continue
                path, ns, p = file(ref, "textures", ".png")
                if path in names:
                    assert p.startswith(("item/", "block/")), f"{name}: {ref} is in no atlas"
                    atlases.add(p.split("/")[0])
                else:
                    assert ns == "minecraft", f"{name}: missing texture {ref}"
            assert len(atlases) <= 1, f"{name} mixes atlases {atlases}"

    def models_in(node):
        if isinstance(node, dict):
            if node.get("type") == "minecraft:model":
                yield node["model"]
            for child in node.values():
                yield from models_in(child)
        elif isinstance(node, list):
            for child in node:
                yield from models_in(child)

    for name in names:
        if "/items/" in name and name.endswith(".json"):
            for ref in models_in(json.loads(z.read(name))):
                assert file(ref, "models", ".json")[0] in names or vanilla_model(ref), f"{name}: missing model {ref}"
    states = json.loads(z.read("assets/minecraft/blockstates/note_block.json"))["variants"]
    custom = [k for k, v in states.items() if v["model"] != "minecraft:block/note_block"]
    assert len(custom) == 3, f"expected 3 custom block states, got {custom}"
    chars = json.loads(z.read("assets/minecraft/font/default.json"))["providers"]
    bitmaps = [c for c in chars if c["type"] == "bitmap"]
    assert len(bitmaps) == 9, f"expected 9 glyphs, got {len(bitmaps)}"
    assert any(c["type"] == "space" for c in chars), "no spacing characters in the font"
    # only the empty track of the one boss bar text HUD's colour; image HUDs must not touch any bar
    sprites = sorted(n for n in names if "boss_bar" in n)
    assert sprites == ["assets/minecraft/textures/gui/sprites/boss_bar/yellow_background.png"], f"boss bar sprites: {sprites}"
    equipment = ["assets/nexoraxen/equipment/ruby.json", "assets/nexoraxen/equipment/sky_elytra.json",
                 "assets/oraxen/equipment/emerald.json", "assets/myitems/equipment/jade.json",
                 "assets/myitems/equipment/old.json"]
    for name in equipment:
        assert name in names, f"missing {name}"
        for layer, entries in json.loads(z.read(name))["layers"].items():
            for entry in entries:
                ns, p = entry["texture"].split(":")
                assert f"assets/{ns}/textures/entity/equipment/{layer}/{p}.png" in names, f"{name}: no {layer} texture"
    assert set(json.loads(z.read(equipment[0]))["layers"]) == {"humanoid", "humanoid_leggings"}
    open(os.path.join(RUN, "pack.mcmeta"), "wb").write(z.read("pack.mcmeta"))
    print(f"PACK OK: {len(names)} files", flush=True)


def check_mcmeta():
    """Parses pack.mcmeta with Mojang's own resource pack codec from the server jar."""
    jars = glob.glob(os.path.join(RUN, "libraries", "**", "*.jar"), recursive=True)
    jars += glob.glob(os.path.join(RUN, "versions", "**", "*.jar"), recursive=True)
    result = subprocess.run(["java", "-cp", os.pathsep.join(jars), os.path.join(ROOT, "ci", "CheckMeta.java"),
                             os.path.join(RUN, "pack.mcmeta")], capture_output=True, text=True, cwd=RUN)
    print(result.stdout[-3000:], result.stderr[-3000:], flush=True)
    assert result.returncode == 0, "Minecraft rejected pack.mcmeta"


shutil.rmtree(RUN, ignore_errors=True)
os.makedirs(RUN)
server_files()
fixtures()
download_server()
if run_bot:
    download_papi()
server = subprocess.Popen(["java", "-Xmx2G", "-jar", "server.jar", "--nogui"], cwd=RUN, text=True,
                          stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)


def pump():
    for line in server.stdout:
        lines.append(line.rstrip())
        print(line.rstrip(), flush=True)


threading.Thread(target=pump, daemon=True).start()
try:
    wait_for(r"Done \(", 600)
    wait_for(r"Loaded 22 items, 3 blocks, 3 furniture, 9 glyphs, 3 sounds, 8 armor, 15 recipes, 7 huds, 2 menus", 5)
    mark = len(lines)
    send("nr selftest")
    selftest(mark)
    mark = len(lines)
    send("nr reload")
    wait_for(r"Reloaded: 22 items", 60, mark)
    time.sleep(3)
    mark = len(lines)
    send("nr selftest")
    selftest(mark)
    sha = wait_for(r"Pack: .* sha1 ([0-9a-f]{40})", 5).group(1)
    assert len(set(re.findall(r"sha1 ([0-9a-f]{40})", "\n".join(lines)))) == 1, "pack hash changed on reload"
    data = get(f"http://127.0.0.1:8163/{sha}.zip")
    validate(data)
    check_mcmeta()
    if run_bot:
        bot = subprocess.Popen(["node", "ci/bot.js"], cwd=ROOT, text=True, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT)
        for line in bot.stdout:
            line = line.rstrip()
            if line.startswith("CMD "):
                send(line[4:])
            else:
                print("[bot]", line, flush=True)
        assert bot.wait(30) == 0, "bot test failed"
        wait_for("<Tester> hello [\ue000-\uf8ff]", 10)
        print("CHAT EMOJI OK", flush=True)
        wait_for(r"PAPI\[\uf804\]\[[\ue000-\uf8ff]\]\[.*[\ue000-\uf8ff].*\]\[4\]END", 10)
        print("PLACEHOLDERS OK", flush=True)
finally:
    if server.poll() is None:
        send("stop")
        try:
            server.wait(90)
        except subprocess.TimeoutExpired:
            server.kill()

bad = [l for l in lines if "com.tomaseu" in l or "Could not load" in l or "Could not pass event" in l
       or ("NexoRaxen" in l and re.search(r"(WARN|ERROR)\]", l))]
assert not bad, "problems in the server log:\n" + "\n".join(bad[:40])
print("SMOKE TEST PASSED", flush=True)
