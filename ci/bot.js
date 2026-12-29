// A real 1.21.4 client: join, take the pack, place and break a custom block and furniture, chat an emoji.
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const cmd = c => console.log('CMD ' + c)
const fail = message => { console.log('FAIL ' + message); process.exit(1) }
setTimeout(() => fail('timeout'), 150000)

const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25565, username: 'Tester', version: '1.21.4', auth: 'offline' })
let packOffered = false
const messages = []
let drops = 0
bot.on('resourcePack', () => { packOffered = true; bot.acceptResourcePack() })
bot.on('messagestr', m => messages.push(m))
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
    const found = bot.inventory.items().find(i => i.name === name)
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

  bot.chat('hello :nrsmile:')
  await sleep(2000)
  // mineflayer prints the original signed text, so smoke.py checks the replaced message in the server log
  console.log('BOT OK')
  process.exit(0)
}

bot.once('spawn', () => main().catch(e => fail(e.stack)))
