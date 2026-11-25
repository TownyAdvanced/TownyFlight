package com.gmail.llmdlio.townyflight;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.gmail.llmdlio.townyflight.event.PlayerFlightChangeEvent;
import com.palmergames.bukkit.util.BukkitTools;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;

import com.gmail.goosius.siegewar.SiegeController;
import com.gmail.goosius.siegewar.enums.SiegeStatus;
import com.gmail.llmdlio.townyflight.config.Settings;
import com.gmail.llmdlio.townyflight.tasks.TempFlightTask;
import com.gmail.llmdlio.townyflight.util.Message;
import com.gmail.llmdlio.townyflight.util.MetaData;
import com.gmail.llmdlio.townyflight.util.Permission;
import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.TownyUniverse;
import com.palmergames.bukkit.towny.object.Resident;
import com.palmergames.bukkit.towny.object.Town;
import com.palmergames.bukkit.towny.utils.CombatUtil;
import org.bukkit.persistence.PersistentDataType;

public class TownyFlightAPI {

	private static TownyFlight plugin;
	private static TownyFlightAPI instance;
	public Set<Player> fallProtectedPlayers = ConcurrentHashMap.newKeySet();
	private static Map<UUID, Boolean> canFlyCache = new ConcurrentHashMap<>();
	private static NamespacedKey forceAllowFlight;
	
	public TownyFlightAPI(TownyFlight plugin) {
		TownyFlightAPI.plugin = plugin;
		forceAllowFlight = new NamespacedKey(plugin, "force_allow_flight");
	}
	
	public static TownyFlightAPI getInstance() {
		if (instance == null)
			instance = new TownyFlightAPI(plugin);
		return instance;
	}

	/**
	 * Returns true if a player can fly according to TownyFlight's rules.
	 * 
	 * @param player {@link Player} to test for flight allowance.
	 * @param silent true will show messages to player.
	 * @return true if the {@link Player} is allowed to fly.
	 **/
	public boolean canFly(Player player, boolean silent) {
		if (player.hasPermission("townyflight.bypass") 
			|| player.getGameMode().equals(GameMode.SPECTATOR) 
			|| player.getGameMode().equals(GameMode.CREATIVE)
			|| getForceAllowFlight(player))
			return true;

		if (!hasTempFlight(player) && !Permission.has(player, "townyflight.command.tfly", silent)) return false;

		Resident resident = TownyUniverse.getInstance().getResident(player.getUniqueId());
		if (resident == null) return false;

		if (warPrevents(player.getLocation(), resident)) {
			if (!silent) Message.of("notDuringWar").to(player);
			return false;
		}

		if (!allowedLocation(player, player.getLocation(), resident)) {
			if (!silent) Message.of("notInTownMsg").to(player);
			return false;
		}
		return true;
	}

	/**
	 * Returns true when a player is at a suitable location, matching the allowed
	 * areas in config.yml.
	 * 
	 * @param player Player to test.
	 * @param location Location to test.
	 * @return true when tempflight is allowed here.
	 */
	private static boolean tempFlightAllowsLocation(Player player, Location location) {
		Resident resident = TownyAPI.getInstance().getResident(player);
		if (resident == null)
			return false;

		if (TownyAPI.getInstance().isWilderness(location))
			return Settings.isAllowedTempFlightArea("wilderness") || player.hasPermission("townyflight.tempflight.wilderness");

		if (Settings.isAllowedTempFlightArea("alltowns") || player.hasPermission("townyflight.tempflight.alltowns"))
			return true;

		Town town = TownyAPI.getInstance().getTown(location);
		if ((Settings.isAllowedTempFlightArea("owntown") || player.hasPermission("townyflight.tempflight.owntown")) && town.hasResident(resident))
			return true;

		if ((Settings.isAllowedTempFlightArea("trustedtowns") || player.hasPermission("townyflight.tempflight.trustedtowns")) && town.getTrustedResidents().contains(resident))
			return true;

		if (!town.hasNation() || !resident.hasTown())
			return false;

		Town residentTown = resident.getTownOrNull();
		if ((Settings.isAllowedTempFlightArea("nationtowns") || player.hasPermission("townyflight.tempflight.nationtowns")) && CombatUtil.isSameNation(town, residentTown))
			return true;

		if ((Settings.isAllowedTempFlightArea("alliedtowns") || player.hasPermission("townyflight.tempflight.alliedtowns")) && CombatUtil.isAlly(town, residentTown))
			return true;

		return false;
	}

	/**
	 * Returns true if a player is allowed to fly at their current location. Checks
	 * if they are in the wilderness, in their own town and if not, whether they
	 * have the alliedtowns permission and if they are in an allied area.
	 * 
	 * @param player   The {@link Player}.
	 * @param location The {@link Location} to test for the player.
	 * @param resident The {@link Resident} of the {@link Player}.
	 * @return true if player is allowed to be flying at their present location.
	 */
	public static boolean allowedLocation(Player player, Location location, Resident resident) {
		if (instance.getForceAllowFlight(player))
			return true;

		if (TownyAPI.getInstance().isWilderness(location))
			return player.hasPermission("townyflight.wilderness") ||
					(hasTempFlight(player) && (Settings.isAllowedTempFlightArea("wilderness") || player.hasPermission("townyflight.tempflight.wilderness")));


		Town town = TownyAPI.getInstance().getTown(location);

		if (player.hasPermission("townyflight.alltowns"))
			return true;

		if (player.hasPermission("townyflight.trustedtowns") && town.hasTrustedResident(resident))
			return true;

		if (MetaData.getFreeFlightMeta(town))
			return true;

		if (hasTempFlight(player) && tempFlightAllowsLocation(player, location))
			return true;

		if (!resident.hasTown())
			return false;

		Town residentTown = resident.getTownOrNull();
		if (residentTown == null)
			return false;

		if (player.hasPermission("townyflight.owntown") && residentTown.getUUID() == town.getUUID())
			return true;

		if (player.hasPermission("townyflight.nationtowns") && CombatUtil.isSameNation(residentTown, town))
			return true;

		if (player.hasPermission("townyflight.alliedtowns") && CombatUtil.isAlly(town, residentTown))
			return true;

		return false;
	}

	/**
	 * Turn off flight from a {@link Player}.
	 * 
	 * @param player the {@link Player} to take flight from.
	 * @param silent true will mean no message is shown to the {@link Player}.
	 * @param forced true if this is a forced deactivation or not.
	 * @param cause  String cause of disabling flight ("", "pvp", "console").
	 */
	@SuppressWarnings("deprecation")
	public void removeFlight(Player player, boolean silent, boolean forced, String cause) {
		PlayerFlightChangeEvent event = new PlayerFlightChangeEvent(player, false);
		BukkitTools.fireEvent(event);
		if (event.isCancelled()) {
			if (!silent && event.getCancelMessage() != null && !event.getCancelMessage().isEmpty()) {
				Message.of(event.getCancelMessage()).serious().to(player);
			}
			return;
		}

		if (!silent) {
			if (forced) {
				String reason = Message.getLangString("flightDeactivatedMsg");
				if (cause == "pvp") reason = Message.getLangString("flightDeactivatedPVPMsg");
				if (cause == "console") reason = Message.getLangString("flightDeactivatedConsoleMsg");
				if (cause == "time") reason = Message.getLangString("flightDeactivatedTimeMsg");
				Message.of(reason + Message.getLangString("flightOffMsg")).to(player);
			} else {
				Message.of("flightOffMsg").to(player);
			}
		}
		if (player.isFlying()) {
			// As of 1.15 the below line does not seem to be reliable.
			player.setFallDistance(-100000);
			// As of 1.15 the below is required.
			if (!player.isOnGround())
				protectFromFall(player);
		}
		player.setAllowFlight(false);
		cachePlayerFlight(player, false);
	}

	/**
	 * Turn flight on for a {@link Player}.
	 * 
	 * @param player {@link Player} who receives flight.
	 * @param silent true will mean no message is shown to the {@link Player}.
	 */
	public void addFlight(Player player, boolean silent) {
		PlayerFlightChangeEvent event = new PlayerFlightChangeEvent(player, true);
		BukkitTools.fireEvent(event);
		if (event.isCancelled()) {
			if (!silent && event.getCancelMessage() != null && !event.getCancelMessage().isEmpty()) {
				Message.of(event.getCancelMessage()).serious().to(player);
			}
			return;
		}

		if (!silent) Message.of("flightOnMsg").to(player);
		player.setAllowFlight(true);
		cachePlayerFlight(player, true);
	}

	/**
	 * Protects a player from receiving fall damage when their flight is revoked.
	 * 
	 * @param player {@link Player} who is losing their flight.
	 */
	public void protectFromFall(Player player) {
		fallProtectedPlayers.add(player);
		plugin.getScheduler().runAsyncLater(() -> removeFallProtection(player), 100);
	}
	
	public boolean removeFallProtection(Player player) {
		return fallProtectedPlayers.remove(player);
	}

	/**
	 * Check if the {@link Player} is able to fly, and remove it if unabled.
	 * 
	 * @param player {@link Player} who is being tested.
	 * @param silent true will mean no message is shown to the {@link Player}.
	 */
	public void testForFlight(Player player, boolean silent) {
		if (!canFly(player, silent)) removeFlight(player, false, true, "");
	}

	/**
	 * Parse over the players online in the server and if they're in the given {@link Town},
	 * and are not given a flight bypass of some kind, remove their flight. Called when
	 * a town has their free flight disabled.
	 */
	public void takeFlightFromPlayersInTown(Town town) {
		for (final Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
			if (player.hasPermission("townyflight.bypass")
				|| !player.getAllowFlight()
				|| TownyAPI.getInstance().isWilderness(player.getLocation())
				|| !TownyAPI.getInstance().getTown(player.getLocation()).equals(town)
				|| TownyFlightAPI.getInstance().canFly(player, true))
				continue;

			TownyFlightAPI.getInstance().removeFlight(player, false, true, "");
		}	
	}

	/**
	 * This method allows the player to fly everywhere, even if they are not in a town. Useful for
	 * plugins that have items that can make you fly.
	 *
	 * @param player {@link Player} who is flying.
	 * @param force  true will allow the player to fly anywhere.
	 */
	public void setForceAllowFlight(Player player, boolean force) {
		player.getPersistentDataContainer().set(forceAllowFlight, PersistentDataType.BYTE, (byte) (force ? 1 : 0));
	}

	/**
	 * This method checks if the player is allowed to fly anywhere
	 *
	 * @param player {@link Player} who is being checked.
	 * @return true if the player is allowed to fly anywhere.
	 */
	public boolean getForceAllowFlight(Player player) {
		return player.getPersistentDataContainer().getOrDefault(forceAllowFlight, PersistentDataType.BYTE, (byte) 0) == 1;
	}

	private static boolean hasTempFlight(Player player) {
		return TempFlightTask.getSeconds(player.getUniqueId()) > 0L;
	}

	private boolean warPrevents(Location location, Resident resident) {
		return Settings.disableDuringWar && (townHasActiveWar(location, resident) || residentIsSieged(location));
	}

	private static boolean townHasActiveWar(Location loc, Resident resident) {
		return (resident.hasTown() && resident.getTownOrNull().hasActiveWar()) || (!TownyAPI.getInstance().isWilderness(loc) && TownyAPI.getInstance().getTown(loc).hasActiveWar());
	}

	private static boolean residentIsSieged(Location location) {
		Town town = TownyAPI.getInstance().getTown(location);
		return Settings.siegeWarFound && town != null && SiegeController.hasSiege(town) && SiegeController.getSiege(town).getStatus().equals(SiegeStatus.IN_PROGRESS);
	}

	public static boolean canFlyAccordingToCache(Player player) {
		if (!canFlyCache.containsKey(player.getUniqueId()))
			cachePlayerFlight(player, TownyFlightAPI.getInstance().canFly(player, true));

		return canFlyCache.get(player.getUniqueId());
	}

	public static void cachePlayerFlight(Player player, boolean canFly) {
		if (canFlyCache.containsKey(player.getUniqueId()) && canFlyCache.get(player.getUniqueId()) == canFly)
			return;
		canFlyCache.put(player.getUniqueId(), canFly);
	}
	
	public static void removeCachedPlayer(Player player) {
		canFlyCache.remove(player.getUniqueId());
	}
}
