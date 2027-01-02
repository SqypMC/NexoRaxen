// A real 1.21.4 client: join, take the pack, place and break a custom block and furniture, chat an emoji.
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const cmd = c => console.log('CMD ' + c)
const fail = message => { console.log('FAIL ' + message); process.exit(1) }
setTimeout(() => fail('timeout'), 420000)

const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25565, username: 'Tester', version: '1.21.4', auth: 'offline' })
let packOffered = false
const messages = []
let drops = 0
bot.on('resourcePack', () => { packOffered = true; bot.acceptResourcePack() })
bot.on('messagestr', m => messages.push(m))
const actionBar = []
const bossBar = []
bot._client.on('action_bar', p => actionBar.push(JSON.stringify(p)))
bot._client.on('system_chat', p => { if (p.isActionBar) actionBar.push(JSON.stringify(p)) })
bot._client.on('boss_bar', p => bossBar.push(JSON.stringify(p)))
bot.on('entitySpawn', e => { if (e.name === 'item') drops++ })
bot.on('error', e => fail('error ' + e.stack))
bot.on('kicked', r => fail('kicked ' + JSON.stringify(r)))

async function main () {
  await sleep(5000)
  if (!packOffered) fail('server did not offer the resource pack')
  console.log('pack offered')

  cmd('nr give Tester amethyst_ore 1'); await sleep(2000)
  let item = bot.inventory.items()[0]
  if (!item) fail('no custom block item received')
  await bot.equip(item, 'hand')
  const ground = bot.blockAt(bot.entity.position.offset(2, -1, 0))
  await bot.placeBlock(ground, new Vec3(0, 1, 0))
  await sleep(1000)
  const spot = ground.position.offset(0, 1, 0)
  const placed = bot.blockAt(spot)
  if (placed.name !== 'note_block') fail('placed ' + placed.name)
  const state = placed.getProperties()
  if (state.instrument !== 'basedrum') fail('wrong state ' + JSON.stringify(state))
  if (bot.inventory.items().length !== 0) fail('item was not consumed')
  console.log('custom block placed', JSON.stringify(state))
  const before = drops
  await bot.dig(placed)
  await sleep(1500)
  if (bot.blockAt(spot).name !== 'air') fail('block not broken')
  if (drops <= before) fail('custom block dropped nothing')
  console.log('custom block broken and dropped')

  console.log('inventory before chair', JSON.stringify(bot.inventory.items().map(i => [i.name, i.count])), 'pos', String(bot.entity.position))
  cmd('clear Tester'); await sleep(1500)
  cmd('nr give Tester chair 1'); await sleep(2000)
  item = bot.inventory.items()[0]
  if (!item) fail('no furniture item received')
  await bot.equip(item, 'hand')
  const ground2 = bot.blockAt(bot.entity.position.offset(-2, -1, 0))
  await bot.activateBlock(ground2, new Vec3(0, 1, 0))
  await sleep(4000)
  console.log('after furniture click: held', bot.heldItem && bot.heldItem.name, 'target', bot.blockAt(ground2.position.offset(0, 1, 0)).name,
    'ground', ground2.name, 'entities', JSON.stringify(Object.values(bot.entities).map(e => e.name)))
  const hitbox = Object.values(bot.entities).find(e => e.name === 'interaction')
  if (!hitbox || !Object.values(bot.entities).some(e => e.name === 'item_display')) fail('furniture did not spawn')
  console.log('furniture placed')
  await bot.lookAt(hitbox.position.offset(0, 0.5, 0), true)
  bot.attack(hitbox)
  await sleep(2000)
  if (bot.entities[hitbox.id]) fail('furniture not removed')
  console.log('furniture broken')

  cmd('clear Tester'); await sleep(1500)
  cmd('nr give Tester ruby_helmet 1'); await sleep(2000)
  const helmet = bot.inventory.items()[0]
  if (!helmet) fail('no armor item received')
  await bot.equip(helmet, 'head'); await sleep(2000)
  if (!bot.inventory.slots[5]) fail('armor was not equipped')
  console.log('custom armor equipped')

  const put = async (name, gridSlot) => {
    const found = (bot.currentWindow || bot.inventory).items().find(i => i.name === name)
    if (!found) fail('missing ' + name)
    await bot.clickWindow(found.slot, 0, 0)
    await bot.clickWindow(gridSlot, 0, 0)
    await sleep(500)
  }
  cmd('clear Tester'); await sleep(1500)
  cmd('nr give Tester ruby 1'); cmd('give Tester stick 1'); await sleep(2000)
  await put('paper', 1); await put('stick', 3); await sleep(1500)
  const out = bot.inventory.slots[0]
  if (!out || out.name !== 'diamond_sword') fail('custom recipe gave ' + (out && out.name))
  await bot.clickWindow(0, 0, 0); await bot.clickWindow(20, 0, 0); await sleep(1500)
  const names = bot.inventory.items().map(i => i.name)
  if (!names.includes('diamond_sword') || names.includes('paper')) fail('crafting left ' + names)
  console.log('custom recipe crafted')

  cmd('clear Tester'); await sleep(1500)
  cmd('nr give Tester fake_pumpkin 1'); await sleep(2000)
  await put('pumpkin', 1); await sleep(1500)
  if (bot.inventory.slots[0]) fail('custom item worked in a vanilla recipe: ' + bot.inventory.slots[0].name)
  console.log('vanilla recipe blocked for custom item')

  const place = async (name, dz) => {
    cmd('clear Tester'); await sleep(1000)
    cmd('give Tester ' + name + ' 1'); await sleep(1500)
    await bot.equip(bot.inventory.items().find(i => i.name === name), 'hand')
    const base = bot.blockAt(bot.entity.position.offset(0, -1, dz))
    await bot.placeBlock(base, new Vec3(0, 1, 0)); await sleep(500)
    return bot.blockAt(base.position.offset(0, 1, 0))
  }
  const slot = n => bot.currentWindow.slots[n]

  // furnace: our recipe cooks, a custom log must not turn into charcoal
  const furnace = await place('furnace', 2)
  cmd('clear Tester'); await sleep(1000)
  cmd('nr give Tester ruby 1'); cmd('nr give Tester fake_log 1'); cmd('give Tester coal 1'); await sleep(2000)
  await bot.openBlock(furnace); await sleep(1000)
  await put('coal', 1); await put('paper', 0); await sleep(8000)
  if (!slot(2) || slot(2).name !== 'redstone' || slot(2).count !== 1) fail('furnace gave ' + JSON.stringify(slot(2)))
  console.log('custom furnace recipe cooked')
  await bot.clickWindow(2, 0, 1); await sleep(500)
  await put('oak_log', 0); await sleep(13000)
  if (slot(2) || !slot(0)) fail('custom item was smelted by a vanilla recipe')
  console.log('vanilla smelting blocked for custom item')
  bot.closeWindow(bot.currentWindow); await sleep(1000)

  // smithing: an enchanted custom base upgrades, a plain vanilla one does not
  const table = await place('smithing_table', -2)
  cmd('clear Tester'); await sleep(1000)
  cmd('nr give Tester ruby_chestplate 1'); await sleep(1500)
  await bot.equip(bot.inventory.items()[0], 'hand'); await sleep(500)
  cmd('enchant Tester protection 1'); cmd('give Tester diamond 2'); cmd('give Tester emerald 2'); await sleep(2000)
  await bot.openBlock(table); await sleep(1000)
  await put('diamond', 0); await put('iron_chestplate', 1); await put('emerald', 2); await sleep(1500)
  if (!slot(3) || slot(3).name !== 'paper') fail('smithing gave ' + JSON.stringify(slot(3)))
  await bot.clickWindow(3, 0, 0); await sleep(500)
  await bot.clickWindow(20, 0, 0); await sleep(1500)
  const after = bot.currentWindow.items().map(i => i.name)
  const left = [0, 1, 2, 3].map(n => slot(n) && [slot(n).name, slot(n).count])
  console.log('after smithing', JSON.stringify({ after, left }))
  if (!after.includes('paper') || slot(1)) fail('smithing result could not be taken')
  console.log('custom smithing recipe upgraded an enchanted item')
  bot.closeWindow(bot.currentWindow); await sleep(1000)
  cmd('clear Tester'); await sleep(1000)
  cmd('give Tester iron_chestplate 1'); cmd('give Tester diamond 1'); cmd('give Tester emerald 1'); await sleep(2000)
  await bot.openBlock(table); await sleep(1000)
  await put('diamond', 0); await put('iron_chestplate', 1); await put('emerald', 2); await sleep(1500)
  if (slot(3)) fail('vanilla chestplate was accepted by the custom smithing recipe')
  console.log('smithing blocked for the vanilla item')
  bot.closeWindow(bot.currentWindow); await sleep(1000)

  // item browser: the bare command, in any capitalisation
  if (bot.currentWindow) bot.closeWindow(bot.currentWindow)
  cmd('clear Tester'); await sleep(1500)
  const opened = async action => {
    const event = new Promise(resolve => bot.once('windowOpen', resolve))
    action()
    const window = await Promise.race([event, sleep(6000)])
    if (!window) fail('no window opened')
    await sleep(1000)
    return window
  }
  const titleOf = window => JSON.stringify(window.title)
  const spacing = /[\uF801-\uF82F]/

  // without op the menus must refuse
  const heard = messages.length
  bot.chat('/nr'); await sleep(1500)
  bot.chat('/nr menu shop'); await sleep(2500)
  bot.chat('/nr hud myitems:energy off'); await sleep(1500)
  if (!messages.slice(heard).some(m => m.includes('gameplay'))) fail('a player could switch off a HUD with triggers')
  if (bot.currentWindow) fail('a player without permission opened a plugin menu')
  const refusals = messages.slice(heard).filter(m => m.includes('permission'))
  if (refusals.length < 2) fail('expected two refusals, got ' + JSON.stringify(messages.slice(heard)))
  console.log('players without permission are refused')
  cmd('op Tester'); await sleep(2000)

  let view = await opened(() => bot.chat('/NexoRaxen'))
  if (!titleOf(view).includes('NexoRaxen items')) fail('browser title ' + titleOf(view))
  if (!view.slots[0] || !view.slots[53]) fail('browser is missing items or buttons')
  await bot.clickWindow(0, 0, 0); await sleep(1500)
  if (bot.currentWindow.items().length !== 1) fail('browser gave ' + bot.currentWindow.items().length + ' items')
  console.log('item browser opened with /NexoRaxen and gave an item')

  view = await opened(() => bot.clickWindow(48, 0, 0))
  if (!titleOf(view).includes('NexoRaxen HUDs')) fail('HUD list title ' + titleOf(view))
  bot.closeWindow(view); await sleep(1000)
  console.log('HUD list opened from the browser')

  cmd('clear Tester'); await sleep(1500)
  view = await opened(() => bot.chat('/nr menu shop'))
  if (titleOf(view).includes('<') || !spacing.test(titleOf(view))) fail('menu title ' + titleOf(view))
  await bot.clickWindow(4, 0, 0); await sleep(2500)
  if (bot.currentWindow) fail('the menu button did not close the menu')
  // open another window so the server resends the whole inventory
  view = await opened(() => bot.chat('/nr'))
  if (!view.items().some(i => i.name === 'diamond')) fail('menu button did not run its command: ' + view.items().map(i => i.name))
  bot.closeWindow(view); await sleep(1000)
  console.log('custom menu opened, its button ran the command and closed it')

  view = await opened(() => cmd('nr selftest title Tester'))
  const other = titleOf(view)
  if (/<shift|<glyph|:offset_/.test(other) || !spacing.test(other)) fail('title tags not replaced: ' + other)
  bot.closeWindow(view); await sleep(1500)
  console.log('tags replaced in a title from outside the plugin')

  // HUDs: action bar text, image HUDs in a boss bar, stats and toggling
  if (!actionBar.some(t => t.includes('HP 20'))) fail('no action bar HUD: ' + actionBar.slice(-2))
  // image HUDs share the action bar, as in ItemsAdder: no boss bar may appear
  const icons = line => (line.match(/[\uE000-\uF800]/g) || []).length
  if (!actionBar.some(t => spacing.test(t) && icons(t) >= 10)) fail('no image HUD on the action bar: ' + actionBar.slice(-1))
  if (bossBar.length) fail('the HUDs opened a boss bar: ' + bossBar[0])
  const imagesBefore = actionBar[actionBar.length - 1]
  cmd('nr stat Tester thirst set 4'); await sleep(2000)
  if (actionBar[actionBar.length - 1] === imagesBefore) fail('image HUD did not update after the stat changed')
  bot.chat('/nr hud status off'); await sleep(2000)
  actionBar.length = 0; await sleep(2000)
  if (actionBar.some(t => t.includes('HP '))) fail('HUD stayed on after turning it off')
  console.log('HUDs shown, updated and toggled')
  cmd('papi parse Tester PAPI[%nexoraxen_shift_-8%][%nexo_nexo_smile%][%img_iasmile%][%iaplayerstat_thirst%]END')
  await sleep(2000)

  // ItemsAdder triggers: over time with biome and sky light, food, the minimum and respawn
  const energy = async () => {
    const from = messages.length
    bot.chat('/nr stat Tester energy get'); await sleep(700)
    const reply = messages.slice(from).find(m => m.includes('energy = '))
    if (!reply) fail('no reply for the energy stat')
    return parseFloat(reply.split('= ')[1])
  }
  cmd('nr hud myitems:energy on Tester'); await sleep(1000)
  const first = await energy(); await sleep(4000)
  const drop = first - await energy()
  // the plains rule takes 0.5 every 2 s; the dark-only rule would take 4 here if sky light were ignored
  if (!(drop >= 0.5 && drop <= 2.5)) fail('over-time triggers changed energy by ' + drop)
  console.log('biome and sky light triggers work')
  cmd('effect give Tester minecraft:hunger 3 255'); await sleep(5000)
  cmd('effect clear Tester minecraft:hunger'); await sleep(1500)
  const hungry = await energy()
  if (hungry !== 0) fail('food trigger left energy at ' + hungry)
  if (Object.keys(bot.entity.effects).length === 0) fail('no potion effect at the minimum')
  console.log('food trigger and the minimum effect work')
  cmd('kill Tester'); await sleep(5000)
  const revived = await energy()
  if (!(revived >= 8)) fail('respawn trigger gave ' + revived)
  actionBar.length = 0; await sleep(2000)
  if (!actionBar.some(t => icons(t) >= 10)) fail('HUDs stopped after respawn')
  console.log('respawn trigger works and HUDs continue')

  bot.chat('hello :nrsmile:')
  await sleep(2000)
  // mineflayer prints the original signed text, so smoke.py checks the replaced message in the server log
  console.log('BOT OK')
  process.exit(0)
}

bot.once('spawn', () => main().catch(e => fail(e.stack)))
