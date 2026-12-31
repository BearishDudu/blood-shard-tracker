package com.vyretracker;

import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.DynamicGridLayout;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.QuantityFormatter;

class VyreTrackerPanel extends PluginPanel
{
	private static final Color RED = new Color(200, 50, 50);
	private static final String[] PERIODS = {"Last session", "Day", "Week", "Month", "Year"};
	private static final long[] HOURS = {0, 24, 24 * 7, 24 * 30, 24 * 365};

	private final JLabel rate = new JLabel("-");
	private final JLabel kills = new JLabel("-");
	private final JLabel shards = new JLabel("-");
	private final JLabel value = new JLabel("-");
	private final JLabel dry = new JLabel("-");
	private final JToggleButton history = new JToggleButton("View shard history");
	private final JLabel[][] cells = new JLabel[PERIODS.length][3];
	private final JPanel log = new JPanel(new DynamicGridLayout(0, 1, 0, 4));
	private final JButton reset = new JButton("Reset kills");
	private final JPanel resetBox = new JPanel(new BorderLayout());
	private VyreTrackerPlugin.Data data;
	private int sessionKills;
	private long sessionStart;

	VyreTrackerPanel(Runnable onReset)
	{
		reset.setBackground(RED);
		reset.setForeground(Color.WHITE);
		reset.setFont(FontManager.getRunescapeBoldFont());
		reset.setFocusPainted(false);
		reset.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		reset.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createRaisedBevelBorder(), new EmptyBorder(6, 8, 6, 8)));
		resetBox.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		resetBox.setBorder(new EmptyBorder(8, 8, 8, 8));
		resetBox.add(reset);
		reset.addActionListener(e ->
		{
			int answer = JOptionPane.showConfirmDialog(this,
				"Reset kill counts? Shard history and kills since last shard are kept.", "Reset kills", JOptionPane.YES_NO_OPTION);
			if (answer == JOptionPane.YES_OPTION)
			{
				onReset.run();
			}
		});
		setBorder(new EmptyBorder(8, 8, 8, 8));
		setLayout(new DynamicGridLayout(0, 1, 0, 8));

		JPanel tiles = new JPanel(new GridLayout(2, 2, 4, 4));
		tiles.add(tile("Kills / hour", rate));
		tiles.add(tile("Total kills", kills));
		tiles.add(tile("Blood shards", shards));
		tiles.add(tile("Total GP", value));

		// the table's background shows through the 1px gaps and draws the lines
		JPanel table = new JPanel(new GridBagLayout());
		table.setBackground(ColorScheme.MEDIUM_GRAY_COLOR);
		table.setBorder(BorderFactory.createLineBorder(ColorScheme.MEDIUM_GRAY_COLOR));
		String[] headers = {"Period", "Kills", "Shards", "GP"};
		for (int c = 0; c < 4; c++)
		{
			addCell(table, label(headers[c], RED), 0, c);
		}
		for (int r = 0; r < PERIODS.length; r++)
		{
			addCell(table, label(PERIODS[r], ColorScheme.LIGHT_GRAY_COLOR), r + 1, 0);
			for (int c = 0; c < 3; c++)
			{
				cells[r][c] = label("-", Color.WHITE);
				addCell(table, cells[r][c], r + 1, c + 1);
			}
		}

		add(tiles);
		add(tile("Kills since last shard", dry));
		add(table);
		add(history);
		add(log);
		log.setVisible(false);
		history.addActionListener(e ->
		{
			log.setVisible(history.isSelected());
			history.setText(history.isSelected() ? "Hide shard history" : "View shard history");
			revalidate();
		});

		new Timer(10_000, e -> draw()).start();
	}

	void showReset(boolean show)
	{
		remove(resetBox);
		if (show)
		{
			// last item, below the shard history
			add(resetBox);
		}
		revalidate();
		repaint();
	}

	private static void addCell(JPanel table, JLabel cell, int row, int column)
	{
		cell.setFont(FontManager.getRunescapeFont());
		cell.setOpaque(true);
		cell.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		cell.setBorder(new EmptyBorder(8, 4, 8, 4));
		cell.setHorizontalAlignment(column == 0 ? SwingConstants.LEFT : SwingConstants.CENTER);

		GridBagConstraints at = new GridBagConstraints();
		at.gridx = column;
		at.gridy = row;
		at.fill = GridBagConstraints.BOTH;
		// the name column keeps its full width, the numbers share the rest
		at.weightx = column == 0 ? 0 : 1;
		at.insets = new Insets(0, 0, row < PERIODS.length ? 1 : 0, column < 3 ? 1 : 0);
		table.add(cell, at);
	}

	private static JLabel label(String text, Color colour)
	{
		JLabel l = new JLabel(text);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(colour);
		return l;
	}

	private static JPanel tile(String title, JLabel number)
	{
		JPanel p = new JPanel(new GridLayout(2, 1));
		p.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		p.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 3, 0, 0, RED), new EmptyBorder(6, 8, 6, 4)));
		number.setFont(FontManager.getRunescapeBoldFont());
		number.setForeground(Color.WHITE);
		p.add(label(title, ColorScheme.LIGHT_GRAY_COLOR));
		p.add(number);
		return p;
	}

	private static String gp(long amount)
	{
		// 8,100,000 -> 8.1M, 950,000 -> 950K
		if (amount >= 999_500)
		{
			return String.format(Locale.US, "%.1f", amount / 1_000_000.0).replace(".0", "") + "M";
		}
		if (amount >= 1_000)
		{
			return Math.round(amount / 1_000.0) + "K";
		}
		return String.valueOf(amount);
	}

	void update(VyreTrackerPlugin.Data d, int killCount, long start)
	{
		data = d;
		sessionKills = killCount;
		sessionStart = start;
		draw();
	}

	private void draw()
	{
		if (data == null)
		{
			return;
		}
		long now = System.currentTimeMillis();
		long elapsed = now - sessionStart;
		rate.setText(sessionKills > 0 && elapsed >= 60_000
			? String.valueOf(sessionKills * VyreTrackerPlugin.HOUR / elapsed) : "-");
		kills.setText(String.format("%,d", data.totalKills));
		shards.setText(String.valueOf(data.shards.size()));
		value.setText(gp(data.shards.stream().mapToLong(s -> s.value).sum()));
		dry.setText(String.format("%,d", data.dryKills));

		for (int r = 0; r < PERIODS.length; r++)
		{
			long hours = HOURS[r];
			long from = r == 0 ? (data.lastSessionKills > 0 ? data.lastSessionStart : Long.MAX_VALUE)
				: now - hours * VyreTrackerPlugin.HOUR;
			int k = r == 0 ? data.lastSessionKills
				: data.hours.tailMap(now / VyreTrackerPlugin.HOUR - hours + 1)
					.values().stream().mapToInt(Integer::intValue).sum();
			cells[r][0].setText(QuantityFormatter.quantityToStackSize(k));
			cells[r][1].setText(String.valueOf(data.shards.stream().filter(s -> s.time >= from).count()));
			cells[r][2].setText(gp(data.shards.stream().filter(s -> s.time >= from).mapToLong(s -> s.value).sum()));
		}

		log.removeAll();
		SimpleDateFormat day = new SimpleDateFormat("dd/MM/yyyy");
		SimpleDateFormat time = new SimpleDateFormat("HH:mm");
		String shownDay = "";
		for (int i = data.shards.size() - 1; i >= 0; i--)
		{
			VyreTrackerPlugin.Shard s = data.shards.get(i);
			String date = day.format(new Date(s.time));
			if (!date.equals(shownDay))
			{
				log.add(label(date, RED));
				shownDay = date;
			}
			log.add(tile(time.format(new Date(s.time)),
				new JLabel(String.format("KC %,d  -  %s gp", s.killCount, gp(s.value)))));
		}
		if (data.shards.isEmpty())
		{
			log.add(label("No shards yet", ColorScheme.LIGHT_GRAY_COLOR));
		}
		revalidate();
		repaint();
	}
}
