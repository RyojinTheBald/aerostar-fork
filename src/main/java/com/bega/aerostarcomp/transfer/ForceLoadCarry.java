package com.bega.aerostarcomp.transfer;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicket;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelTicketInfo;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;

/**
 * Carries a ship's force-load tickets across a jump.
 *
 * Sable keeps a ship loaded with nobody near through tickets filed under the ship's id
 * ("/sable forceload", and add-ons such as SSRD's "/ssrd forceload"). A jump removes the
 * ship and builds a new one with a new id in the destination, and Sable drops a removed
 * ship's tickets, so without this a force-loaded ship stops being force-loaded every time
 * it travels.
 *
 * Kept in a class of its own on purpose: the ticket classes are newer than the rest of
 * what this mod uses from Sable, and a Sable without them must fail here, where the
 * caller catches it, and not while the transfer class itself is being loaded.
 */
final class ForceLoadCarry {
   private ForceLoadCarry() {
   }

   /** The tickets on a ship, copied out before the ship is removed. Never null. */
   static Object take(ServerSubLevelContainer container, ServerSubLevel ship) {
      List<SubLevelLoadingTicket<?>> held = new ArrayList<>();
      SubLevelTicketInfo info = container.getAllTickets().get(ship.getUniqueId());
      if (info != null) {
         held.addAll(info.tickets());
      }

      return held;
   }

   /** Puts tickets from {@link #take} onto the ship that arrived. Returns how many were added. */
   static int give(ServerSubLevelContainer container, ServerSubLevel ship, Object taken) {
      if (!(taken instanceof List<?> held)) {
         return 0;
      }

      int added = 0;

      for (Object entry : held) {
         if (entry instanceof SubLevelLoadingTicket<?> ticket && add(container, ship, ticket)) {
            added++;
         }
      }

      return added;
   }

   private static <T> boolean add(ServerSubLevelContainer container, ServerSubLevel ship, SubLevelLoadingTicket<T> ticket) {
      return container.addForceLoadTicket(ship, ticket.type(), ticket.key());
   }
}
