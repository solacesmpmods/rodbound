# Rodbound

Server-side Fabric mod for Minecraft 26.2. Each fishing rod is linked to the pearl stasis chamber its own bobber set, so using any other rod never fires it.

## Download

Download [`rodbound-1.2.0.jar`](docs/download/rodbound-1.2.0.jar), or the newest jar from the [Releases page](../../releases/latest). It needs Minecraft 26.2, Fabric Loader 0.19.3 or newer, Fabric API and Java 25.

## Install

Put the jar in the server's `mods/` folder with Fabric API. Players don't need it.

**Remove Stasis Latch first.** Rodbound includes its chamber-holding behaviour, and the server won't start with both. Chambers already set with Stasis Latch are imported the first time Rodbound starts. They aren't tied to a rod, so any of the owner's unlinked rods fires them, as before.

## How it works

- A chamber is a wooden, light weighted (gold) or heavy weighted (iron) pressure plate with a trapdoor touching it, or touching the block under it. Stone plates are left as in vanilla.
- A held weighted plate keeps outputting the strength the bobber gave it (1), as if the bobber were still there.
- When a bobber lands on the plate, the rod that cast it is linked, and its tooltip says what it is linked to (see below).
- The plate stays pressed until the link ends, whether or not the bobber or chunk is loaded. Links are saved with the world.
- The owner using the linked rod fires the chamber from anywhere, and the rod goes back to normal.
- Other rods cast and reel as usual. They no longer pick up a bobber left at a chamber, in an unloaded chunk or in another dimension.
- Only the player who set the chamber can fire it. For anyone else, the linked rod does nothing.
- Casting another of your rods onto the plate moves the link to that rod (for lost rods).
- Breaking the plate or trapdoor ends the link, and the rod's tooltip goes within a second.

## Pearl chambers and redstone machines

When a rod links, the mod looks for an ender pearl within 16 blocks of the plate (`pearlradius`), whichever chunk it's in. The tooltip then reads "Linked to an ender pearl stasis chamber" or "Linked to a redstone machine". A redstone-machine link becomes a pearl-chamber link as soon as a pearl turns up in range, so throwing the pearl in after casting works. It never switches back.

Links from 1.0.x or Stasis Latch read "Linked to a stasis chamber" until checked (the chamber loaded with its owner online). Until then they count as pearl chambers.

## Combat

Hitting another player, or being hit by one (arrows and other projectiles included), puts both players in combat for 15 minutes; each new hit restarts it. In combat, rods linked to pearl chambers can't fire them, and show the vanilla cooldown sweep. Redstone-machine rods and plain rods work as normal. Combat carries over relogs and restarts, and ends when you die.

## Operator command

- `/rodbound`: show the settings
- `/rodbound pearlradius <1-128>`: how many blocks from the plate to look for a pearl (default 16). Pearls in unloaded chunks aren't seen
- `/rodbound combatcooldown <time>`: e.g. `15m` (default), `90s`, `1h30m`, or a bare number of minutes, up to 24h. `0` turns combat off. Lowering it shortens current combat too
- `/rodbound combat clear <players>`: take players out of combat

Settings are saved with the world in `data/rodbound/state.dat`.

## Build

`./gradlew build` with JDK 25.

## Releasing

Change `version` in `gradle.properties`, build, copy the new jar from `build/libs/` into `docs/download/` (and update its name in `docs/index.html` and above), commit, then push a matching tag (`git tag v1.2.1 && git push --tags`). GitHub Actions builds the jar, runs the tests and publishes a release with the jar attached. The download site in `docs/` always links to the newest release. The jar is in `build/libs/`. This also runs the in-game tests; add `-x runGameTest` to skip them.

## Code

- `ChamberLinks`: the rules for plates and rods
- `ChamberRelease`: loads a fired chamber's chunk until its plate lets go
- `LinkData`: saved links (`data/rodbound/links.dat`) and the Stasis Latch import
- `RodTag`: the link id, tooltip and cooldown group on the rod item
- `Combat`, `RodboundState`, `RodboundCommand`: combat, saved settings, `/rodbound`
- `mixin/`: hooks into the rod, the bobber and the pressure plate
