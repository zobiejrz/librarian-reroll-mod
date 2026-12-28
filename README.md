

<div align="center">

# librarian-reroll

A client-only Fabric mod for predicting novice Librarian trades, inspired by [villageroll.com](https://villageroll.com).

[![Version](https://img.shields.io/badge/version-1.1.0-orange)](https://github.com/zobiejrz/librarian-reroll-mod/releases)
[![License](https://img.shields.io/badge/license-Unlicense-blue)](LICENSE)
[![Minecraft](https://img.shields.io/badge/Minecraft-26.3-green)](https://www.minecraft.net/)

[Download](https://github.com/zobiejrz/librarian-reroll-mod/releases) · [Issues](https://github.com/zobiejrz/librarian-reroll-mod/issues)

</div>

---

## About

A client-only Fabric mod for Minecraft Java 26.3. It predicts novice Librarian trades the way [villageroll.com](https://villageroll.com) does, and rerolls a Librarian for you until it offers the enchanted book you asked for.

Since Java 26.1, a novice Librarian's two offers come from a world-wide random sequence,
`minecraft:trade_set/librarian/level_1`, seeded from the world seed. Every villager that becomes a
Librarian anywhere in the world takes the next roll. So with the seed and your position in the
sequence, every future roll is known: which two offers, which enchantment, which level, and the base price.

- **Singleplayer (and the host of a LAN world):** the mod reads the seed and the sequence's exact state from the integrated server. Nothing to set up, and it's always exact.
- **On a server:** type the world seed into the menu. The mod then finds your place in the sequence from the Librarian trades it sees, like villageroll.com's "Find my spot". Rerolling a couple of times (by hand or with the bot) is enough. It remembers the seed and position per server, and resyncs on its own if other players or village Librarians use up rolls.

The bot uses ordinary client actions: break the lectern, wait for the villager to lose its job, place the lectern, wait for it to take the job, open its trades, read them, repeat. It stops with the trade menu open when the offers include your target. **Trade once to lock the villager in.**

The bot works without a seed too. The seed just tells you how far away your book is before you start, and how much cheaper it gets if you keep going.

![Screenshot of in-game menu](./docs/images/Menu%20Screenshot.png)

## Features

- **Find enchantments for a specified price**: Input prices you are looking for specific enchantments, then automatically reroll the librarian's trades to find them.
- **Automatically preserve axe durability**: Swaps to available axes, or stops if they are all low durability.
- **Search for several enchantments at once**: Can create a list of enchantments/prices you are searching for at the same time.

## Requirements

| | Version |
|---|---|
| Minecraft | Java Edition 26.3 |
| Mod loader | [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.1 or newer |
| Java | 25 or newer (the official launcher includes it) |
| Dependencies | [Fabric API](https://modrinth.com/mod/fabric-api) for 26.3 (built against 0.166.2+26.3) |

**Side:** Client only. Servers don't need it installed.

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for Minecraft 26.3.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) for 26.3 and put it in your `mods` folder.
3. Download the mod's `.jar` from [Releases](https://github.com/zobiejrz/librarian-reroll-mod/releases) (or [build it yourself](#building-from-source)) and put it in your `mods` folder.
4. Launch Minecraft with the Fabric 26.3 profile.

The `mods` folder is inside your Minecraft folder:

- **Windows:** `%appdata%\.minecraft\mods`
- **macOS:** `~/Library/Application Support/minecraft/mods`
- **Linux:** `~/.minecraft/mods`

## Usage

### Getting started

1. Trap an untraded villager next to the spot where the lectern goes, and stand right next to the lectern so you pick the broken one back up.
2. Put an axe and some lecterns in your hotbar. Spare lecterns in your inventory get moved into the hotbar when needed.
3. Press **J** to open the menu. In singleplayer the seed is read from the world. On a server, type in the world seed; the mod finds its place in the sequence after a couple of rerolls.
4. Pick an enchantment, a level and a max price, then press **Add**. Add as many targets as you want, and remove one with its **×**. The list is saved between sessions.
5. Look at the lectern (or the block it sits on) and press **Start rerolling**.
6. The bot stops at the first reroll that matches any target and leaves the trade menu open. Trade once to lock the villager in.

To stop early, open the menu and press **Stop rerolling**. If the bot pauses (axe nearly worn out, or no targets left), fix it and press **Resume**.

Prices are base prices, before discounts.

### Controls

| Action | Default key |
|---|---|
| Open the Librarian Reroll menu | `J` (rebind under Controls → Librarian Reroll). With Zobrist Radial installed, its key instead |
| Dropdown: jump to an entry | Type its first letter |
| Dropdown: move, pick, close | `↑` `↓`, `Enter`, `Esc` |
| Scroll the target list | Mouse wheel |

## Configuration

Config file: `config/librarian-reroll.json` (edit with the game closed)

| Option | Default | Description |
|---|---|---|
| `actionDelayTicks` | `2` | Ticks between the bot's actions. |
| `minToolDurability` | `10` | The bot won't use an axe with this much durability or less. |
| `maxRerolls` | `2000` | The bot stops after this many rerolls without a match. |

## Disclaimers

- **Not affiliated with [villageroll.com](https://villageroll.com)** - No affiliation, but learned how village trades work through them. If you want to do this same process by hand without the mod, cannot recommend them enough.
- **This is 100% AI made** - with the sole exception of this README file, this project was made with AI. It is essentially low-effort slop, and will only see updates as I need them.
- **Servers might explicitly disallow this** - I made this for my own use on my own private server with people I know. I put in zero effort to dodging anti-cheat or obfuscation of any kind, use at your own risk.
- **Trade Reblancing changes behavior** - If you are in a world with trade rebalancing enabled, this means the enchanted books available to librarians is more biome/tier dependant ([see here for more on how](https://minecraft.wiki/w/Villager_Trade_Rebalance)). This mod will still work, but you might select an enchantment no longer available to the villager you are trading with, in which case you'll always fail by reaching `maxRerolls`.

## Building from source

Needs JDK 25. The Gradle wrapper downloads everything else.

```bash
git clone https://github.com/zobiejrz/librarian-reroll-mod.git
cd librarian-reroll-mod
./gradlew build
```

The jar ends up in `build/libs/librarian-reroll-<version>.jar`.

### Running tests

```bash
./gradlew runGameTest
```

Headless: checks predictions against real villagers on a test server, plus the target search, server sync and config loading.

```bash
./gradlew runClientGameTest
```

Opens a game window and runs the menu and bot end to end in a singleplayer world. The dedicated-server part is skipped unless you accept the Minecraft EULA by setting `eula=true` in `build/run/clientGameTest/eula.txt`.

## Contributing

As explained above, this project is essentially low-effort slop, made only slightly palatable because a) I'm not pretending and b) I'm barely sharing this with the public. You are *explicitly* encouraged and allowed to make any changes in your own copy however you see fit.

You are also more than welcome to report bugs, suggest features, and open pull requests.

## License

Released into the public domain under the [Unlicense](https://unlicense.org/). See [LICENSE](LICENSE).