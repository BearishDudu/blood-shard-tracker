package com.vyretracker;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.*;
import net.runelite.api.events.*;
import net.runelite.client.RuneLite;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.NpcLootReceived;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(name = "Blood Shard Tracker", description = "Vyrewatch Sentinel kills and blood shards")
public class VyreTrackerPlugin extends Plugin
{
	private static final String NPC_NAME = "Vyrewatch Sentinel";
	private static final int BLOOD_SHARD = 24777;
	static final long HOUR = 3_600_000L;
	private static final Logger log = LoggerFactory.getLogger(VyreTrackerPlugin.class);

	public static class Shard
	{
		long time;
		int killCount;
		long value;
	}

	public static class Data
	{
		int totalKills;
		int lastSessionKills;
		long lastSessionStart;
		int dryKills;
		// kills grouped by hour, so the save file stays small
		TreeMap<Long, Integer> hours = new TreeMap<>();
		List<Shard> shards = new ArrayList<>();
	}

	@Inject private Client client;
	@Inject private ClientThread clientThread;
	@Inject private ClientToolbar toolbar;
	@Inject private ItemManager itemManager;
	@Inject private Gson gson;
	@Inject private VyreTrackerConfig config;

	@Provides
	VyreTrackerConfig provideConfig(ConfigManager manager)
	{
		return manager.getConfig(VyreTrackerConfig.class);
	}

	private final Set<NPC> fighting = new HashSet<>();
	private VyreTrackerPanel panel;
	private NavigationButton button;
	private Data data;
	private long account = -1;
	private long sessionStart;
	private int sessionKills;

	@Override
	protected void startUp()
	{
		panel = new VyreTrackerPanel(() -> clientThread.invoke(this::resetKills));
		panel.showReset(config.showReset());
		button = NavigationButton.builder().tooltip("Blood Shard Tracker").icon(ImageUtil.loadImageResource(VyreTrackerPlugin.class, "icon.png")).panel(panel).build();
		toolbar.addNavigation(button);
		clientThread.invoke(this::load);
	}

	@Override
	protected void shutDown()
	{
		toolbar.removeNavigation(button);
		fighting.clear();
		data = null;
		account = -1;
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged e)
	{
		if (e.getGameState() == GameState.LOGGED_IN)
		{
			load();
		}
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied e)
	{
		if (e.getActor() instanceof NPC && NPC_NAME.equals(e.getActor().getName())
			&& e.getHitsplat().isMine())
		{
			fighting.add((NPC) e.getActor());
		}
	}

	@Subscribe
	public void onActorDeath(ActorDeath e)
	{
		if (data == null || !fighting.remove(e.getActor()))
		{
			return;
		}
		long now = System.currentTimeMillis();
		if (sessionKills == 0)
		{
			sessionStart = now;
		}
		sessionKills++;
		data.totalKills++;
		data.dryKills++;
		data.lastSessionKills = sessionKills;
		data.lastSessionStart = sessionStart;
		data.hours.merge(now / HOUR, 1, Integer::sum);
		save();
		refresh();
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned e)
	{
		fighting.remove(e.getNpc());
	}

	@Subscribe
	public void onNpcLootReceived(NpcLootReceived e)
	{
		if (data == null || !NPC_NAME.equals(e.getNpc().getName()))
		{
			return;
		}
		for (ItemStack item : e.getItems())
		{
			if (item.getId() != BLOOD_SHARD)
			{
				continue;
			}
			for (int i = 0; i < item.getQuantity(); i++)
			{
				Shard s = new Shard();
				s.time = System.currentTimeMillis();
				s.killCount = data.totalKills;
				s.value = itemManager.getItemPrice(BLOOD_SHARD);
				data.shards.add(s);
				data.dryKills = 0;
			}
			save();
			refresh();
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged e)
	{
		if ("bloodshardtracker".equals(e.getGroup()))
		{
			boolean show = config.showReset();
			VyreTrackerPanel p = panel;
			SwingUtilities.invokeLater(() -> p.showReset(show));
		}
	}

	// Clears kill counts but keeps the shard history and the dry streak
	private void resetKills()
	{
		if (data == null)
		{
			return;
		}
		data.totalKills = 0;
		data.lastSessionKills = 0;
		data.hours.clear();
		sessionKills = 0;
		save();
		refresh();
	}

	private File file()
	{
		return new File(new File(RuneLite.RUNELITE_DIR, "vyre-tracker"), account + ".json");
	}

	private void load()
	{
		long hash = client.getAccountHash();
		if (hash == -1 || (hash == account && data != null))
		{
			return;
		}
		account = hash;
		sessionKills = 0;
		fighting.clear();
		try
		{
			data = file().exists()
				? gson.fromJson(new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8), Data.class)
				: new Data();
		}
		catch (Exception ex)
		{
			data = null; // never overwrite a save we could not read
			log.warn("Could not read tracker data", ex);
		}
		if (data != null)
		{
			// saves from older versions have no dry streak, so rebuild it from the kill counts
			int lastShard = data.shards.isEmpty() ? 0 : data.shards.get(data.shards.size() - 1).killCount;
			data.dryKills = Math.max(data.dryKills, data.totalKills - lastShard);
		}
		refresh();
	}

	private void save()
	{
		try
		{
			File target = file();
			target.getParentFile().mkdirs();
			File tmp = new File(target.getPath() + ".tmp");
			Files.write(tmp.toPath(), gson.toJson(data).getBytes(StandardCharsets.UTF_8));
			Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
		catch (Exception ex)
		{
			log.warn("Could not save tracker data", ex);
		}
	}

	// Hands the panel a copy, so the UI thread never reads live data
	private void refresh()
	{
		if (data == null)
		{
			return;
		}
		Data copy = gson.fromJson(gson.toJson(data), Data.class);
		int kills = sessionKills;
		long start = sessionStart;
		VyreTrackerPanel p = panel;
		SwingUtilities.invokeLater(() -> p.update(copy, kills, start));
	}
}
