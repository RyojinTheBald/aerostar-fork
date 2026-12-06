# Changes in this fork

This is a modified fork of AeroStar 1.0.1 by Gabriel (BEGA), which is itself a fork of
"Create: Northstar-Aeronautics Compatibility" by Vladi-YT-Dev. Both are MIT licensed; see `LICENSE`.

The original source is not published. This project was started from a decompile of the released
1.0.1 jar and then edited by hand, so local variable names and layout differ from the author's code.

## 1.5.2-aocgt

- A ship's force-load tickets now travel with it. Sable keeps a ship loaded with nobody near through
  tickets filed under the ship's id (`/sable forceload`, or an add-on such as SSRD's `/ssrd forceload`).
  A jump removes the ship and builds a new one with a new id, and Sable drops a removed ship's tickets,
  so a force-loaded ship used to stop being force-loaded each time it travelled. The tickets are now
  copied off before the ship is removed and put on the ship that arrives. If that fails, the jump goes
  ahead and the log says so.

## 1.5.1-aocgt

- The steadying in orbits with a pull now also damps sideways drift, lightly. A ship hovering on its
  thrusters kept any sideways speed it picked up, and one left in loaded chunks would wander off and
  not be found again. It now comes to rest where it is left.

## 1.5.0-aocgt

- Found the cause of players being shown out in ship storage space after a jump, with no ship. It is
  a fault in Sable, not timing. A player who changes dimension stays on the watch lists of the ships
  left behind; Sable then tells their game to drop each of those ships, naming it only by its storage
  slot, and the game, now in the new dimension, drops whatever ship has that slot there. A dimension's
  first ship always takes the first slot, so that is often the ship just arrived on. The mod now takes
  a player off those lists the moment they change dimension, by any means, so nothing stale is sent.
- With that understood, the wait before a player is sat back down after a jump goes from three seconds
  to one (`seat_delay_ticks`, now 20).
- In an orbit with a pull, ships are now steadied: turned keel-down, with their tipping and their
  bobbing damped. Held up by thrusters in a vacuum a ship has nothing to stop it rocking, and the
  redstone sensors available for correcting it react too late and make it worse. Turning about the
  vertical is not affected. `"ship_steadying"` on the world's entry scales it; 0 turns it off.
- The push that makes ships float in orbits was applied along the ship's own axes instead of the
  world's (the original mod does the same). A tilted ship was therefore pushed off to one side: slowly
  in an ordinary orbit, hard where the pull is strong. It is now turned into the ship's axes first.

## 1.4.2-aocgt

- In an orbit with a pull on ships, blocks can only be placed on a ship. Anything placed in open space
  by using an item is refused, whether by a player or by a machine acting as one (a Deployer). Players
  in creative mode are exempt. Not covered: blocks that appear without an item being used, such as
  those set by commands or formed where fluids meet.

## 1.4.1-aocgt

- In an orbit with a pull on ships, neither the Physics Assembler nor the Orbital Physics Assembler will
  take a ship apart. A ship taken apart becomes ordinary blocks, which never fall, so it was a way to
  stay in such an orbit with no thrust at all.

## 1.4.0-aocgt

- An orbit can have a pull on ships: `"ship_gravity"` on a world in `config/aerostarcomp-worlds.json`,
  in blocks per second squared (Sable's figure for Earth's surface is 11). Left out, ships float as
  before. The pull replaces whatever the dimension's physics file gives for gravity.
- In an orbit with a pull and no world underneath, a ship that sinks 64 blocks below the bottom of the
  world is destroyed. Anyone aboard is put off there first and left to the void.
- A ship that has just arrived now floats until its seated pilot has been sat back down, on planets as
  well as in orbits. Until now a ship with no lift fell away from under the pilot during that wait.

## 1.3.1-aocgt

- After a jump, a seated player is now held by riding an invisible entity placed where their seat is,
  from the moment they arrive until they are sat down. Riding, they can neither fall nor walk off.
  1.2.4 and 1.2.5 held them with Sable's login freeze instead; jumping from Earth orbit to Earth with
  1.3.0 the player still fell to the ground before being sat down (6 Dec). Why the freeze did not hold
  there was not established; the new hold does not depend on it.
- With the freeze gone, so is the sign it gave that the player's game had the ship. The wait is a set
  time again: 60 ticks after the game confirms the change of dimension, the one value that has been
  tried. It can be changed without rebuilding: `"seat_delay_ticks": 40` beside `"worlds"` in
  `config/aerostarcomp-worlds.json`. Too short and a player can be sat on a ship their game has not
  loaded, which shows them far away in ship storage space.
- A ship with no lift still falls on arriving at a planet, and now does so while its pilot is held
  at the arrival point; they are sat back on it wherever it has got to when the wait is over.

## 1.3.0-aocgt

- New recipe type `aerostarcomp:charted_star_map`: shapeless crafting that also needs a Northstar Space
  Atlas holding at least `required_science` for the world named in `planet`. The atlas stays in the grid.
  With it a modpack can make a Star Map something that has to be observed at the telescope first, as
  Northstar's rocket destinations are. The mod still ships no Star Map recipes of its own.
- The atlas is read through its saved form, so the mod still does not need Northstar to build.

## 1.2.5-aocgt

- After a jump, a seated player is sat down a tenth of a second after their game sets them down at the
  seat, instead of 0.4 seconds. 1.2.4 left a moment in which they could walk off, and walking more than
  a block away from the seat pushed the sit-down back to two seconds. The check is now: at the seat for
  two ticks in a row and not moving between them, which a player falling past the seat cannot satisfy.

## 1.2.4-aocgt

- After a jump, a seated player no longer falls while waiting to be sat back down. 1.2.3 made them wait
  three seconds with nothing under them: on Earth that was a fall from the arrival height to the
  ground (seen on 6 Dec). They now arrive 2.5 blocks above their seat and are held there, on their own
  screen, by the mechanism Sable uses for players who log in aboard a ship. Their game releases them
  onto the seat once it has the ship.
- The fixed three-second wait is gone. The player is sat down 0.4 seconds after their game has set them
  down at the seat, which is the sign that it has the ship. If they leave the waiting spot and do not
  reach the seat (a ship that arrived upside down), they are sat down two seconds later; in any case
  after ten seconds.
- The server log says which of the three it was: `[REMOUNT] sitting ... down N ticks after the change
  of dimension: ...`.

## 1.2.3-aocgt

- After a jump, a seated player is sat back down three seconds after their game has confirmed the
  change of dimension, instead of half a second after the jump. Sat down too early, the player's screen
  showed them alone in ship storage space while the server had them on the ship. The original mod has
  the same half-second wait.

## 1.2.2-aocgt

- Whether a player is on a ship is now noted once a second, not only at logout. A game that crashes
  or is killed never logs out, and the next login then treated the player as not having been on a ship:
  they were left sitting in a saved seat inside the area where Sable stores ships' blocks, some twenty
  million blocks out, with no ship (seen on 6 Dec after the hang above was closed by force).
- A player found in that storage area at login is now always moved out of it: back to their ship if
  there is a login point for it, otherwise to the world spawn, with a message.

## 1.2.1-aocgt

- Fixed a hang on "Loading terrain" when logging in. A player who had quit while seated was sat back
  down as soon as their ship appeared, which could be before their own game had finished loading; it
  then never left the loading screen, while the server carried on. The mod now waits five seconds after
  the ship and seat are in place. 1.1.0 and 1.2.0 have this fault.

## 1.2.0-aocgt

- A modpack can add destinations with a config file, `config/aerostarcomp-worlds.json`, without
  changing the mod. See `travel/WorldsConfig.java`. Each added world can have its own Star Map.
- An orbit may have nothing underneath it. Such a place can only be left with a Star Map, and
  nothing is caught when it sinks below height 20.

## 1.1.0-aocgt

### Works with Northstar 0.6
- Northstar's dimensions and its Interplanetary Navigator are looked up by id. The mod no longer
  uses any of Northstar's classes, so it does not break when Northstar moves its code around
  (1.0.1 fails to load with Northstar 0.6 for that reason).
- Northstar 0.6 has no Star Map item, so the mod now has its own: `aerostarcomp:star_map_earth`,
  `_moon`, `_mars`, `_venus` and `_mercury`. They have no recipes; a modpack adds them.
  The old `northstar:star_map` is still accepted where it exists.

### Travel goes through orbits
All of the rules are in `travel/Worlds.java`.
- From a surface the drive only goes up, to the orbit above it. No Star Map needed.
  The Moon has no orbit dimension, so it leads to Earth orbit.
- From an orbit with an empty slot, or with the map of the world below, the drive goes down to that world.
- From an orbit with any other Star Map, the drive goes to that world's orbit (a Moon map arrives
  above the Moon's surface).
- On a surface, a Star Map in the slot is not used until the ship is in orbit. The drive's screen and the
  goggles show both legs: "Destination: Earth Orbit" and underneath "Then: Venus Orbit".
- Leaving a surface: climb above 1750. Leaving an orbit for another world: climb above 600.
  Going down: descend below 20.
- Going from one planet to another needs an Interplanetary Navigator on the ship. The Moon counts as Earth.
- Mars, Venus and Mercury orbit are now real destinations, with zero gravity for ships and with
  ships and players falling to the planet when they sink below 20, as Earth orbit already had.
- A ship arriving in an orbit is no longer given a downward push, which made it drift down and fall out.
- A drive is switched off when its ship arrives. Before, it stayed armed inside the saved ship data.

### Fixes that matter with more than one ship or player
- A drive now moves the ship it is built on. 1.0.1 took the first ship it found in the dimension.
- `/drivetransfer` now moves the ship the player stands on or sits in. 1.0.1 fell back to the first
  ship in the dimension for any seated player.
- Only players in a seat that is part of the ship travel with it as seated passengers. 1.0.1 took
  every seated player in the dimension.
- A seat is only rebuilt after a transfer if it is part of the ship. 1.0.1 rebuilt a chair standing
  next to the ship at its old coordinates in the new dimension and put the player in it.

- A ship no longer arrives inside another one. Ships arrive above the spot they left from, so two ships
  from the same dock used to appear in the same place. The second now arrives in the nearest free place to the east.

- After a transfer, a seated player is sat down on the ship's own seat block the way Create does it, and
  Sable is told which ship they are now on.
- Logging out on a ship outside the Overworld and coming back now puts the player on the ship
  (`transfer/ShipLogin.java`), and sits them back down if they left seated. Two causes, both fixed:
  - Sable 2.0.6 looks up a returning player's "login point" in the Overworld whatever dimension they
    are in, so it never finds the right one elsewhere. AeroStar now repeats Sable's steps in the right dimension.
  - During a transfer AeroStar saved each player's data, which made Sable record a login point for the
    ship being left. That stale point was what Sable then found: the player came back at the old ship's
    height and was not seated. Players are no longer saved during a transfer, and the old point is removed.

### Smaller things
- The "Transfer:" log line shows the ship's position (its placeholders were never filled in).
- Decompiler leftovers (raw casts, generated loop labels) cleaned up where the code was touched.
