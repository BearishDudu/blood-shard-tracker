package com.vyretracker;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("bloodshardtracker")
public interface VyreTrackerConfig extends Config
{
	@ConfigItem(
		keyName = "showReset",
		name = "Show reset kills button",
		description = "Adds a button to the panel that resets your kill counts"
	)
	default boolean showReset()
	{
		return false;
	}
}
