# Changes in this fork

This is a modified fork of AeroStar 1.0.1 by Gabriel (BEGA), which is itself a fork of
"Create: Northstar-Aeronautics Compatibility" by Vladi-YT-Dev. Both are MIT licensed; see `LICENSE`.

The original source is not published. This project was started from a decompile of the released
1.0.1 jar and then edited by hand, so local variable names and layout differ from the author's code.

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
