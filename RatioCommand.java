package com.bwgratio.command;

import com.bwgratio.BwgTerrainRatio;
import com.bwgratio.config.RatioConfig;
import com.bwgratio.core.RatioEngine;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;
import java.util.Locale;

/**
 * /bwgratio        查看当前权重表
 * /bwgratio reload 重新读配置文件（需要管理员权限）
 *
 * <p>所有文字都走语言文件（assets/bwg_terrain_ratio/lang/），跟随客户端语言；
 * 数字统一转成字符串再作为 %s 参数传入，避免不同版本对格式化参数类型的处理差异。
 */
public final class RatioCommand {

	private static final int MAX_LINES = 12;

	private RatioCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(CommandManager.literal("bwgratio")
						.executes(context -> info(context.getSource()))
						.then(CommandManager.literal("reload")
								.requires(source -> source.hasPermissionLevel(2))
								.executes(context -> reload(context.getSource())))));
	}

	private static int info(ServerCommandSource source) {
		RatioConfig config = BwgTerrainRatio.config();
		double achieved = RatioEngine.achievedShare();

		source.sendFeedback(() -> Text.translatable("bwg_terrain_ratio.command.header").formatted(Formatting.GOLD), false);

		MutableText enabled = config.enabled
				? Text.translatable("bwg_terrain_ratio.command.yes")
				: Text.translatable("bwg_terrain_ratio.command.no");
		Text actual = achieved < 0
				? Text.translatable("bwg_terrain_ratio.command.inactive")
				: Text.literal(percent(achieved));

		source.sendFeedback(() -> Text.translatable("bwg_terrain_ratio.command.summary",
						enabled,
						percent(config.bwgShare),
						actual,
						Integer.toString(RatioEngine.achievedTotal()))
				.formatted(Formatting.GRAY), false);

		List<RatioEngine.RegionWeight> snapshot = RatioEngine.snapshot();
		if (snapshot.isEmpty()) {
			source.sendFeedback(() -> Text.translatable("bwg_terrain_ratio.command.not_ready")
					.formatted(Formatting.RED), false);
			return 1;
		}

		int total = RatioEngine.achievedTotal();
		for (int i = 0; i < snapshot.size() && i < MAX_LINES; i++) {
			RatioEngine.RegionWeight region = snapshot.get(i);
			MutableText tag = Text.translatable(region.bwg()
					? "bwg_terrain_ratio.command.region.bwg"
					: "bwg_terrain_ratio.command.region.other");
			String original = Integer.toString(region.original());
			String adjusted = Integer.toString(region.adjusted());
			String share = percent(region.share(total));

			source.sendFeedback(() -> Text.translatable("bwg_terrain_ratio.command.region.line",
							tag, region.name(), original, adjusted, share)
					.formatted(region.bwg() ? Formatting.GREEN : Formatting.DARK_GRAY), false);
		}

		if (snapshot.size() > MAX_LINES) {
			String hidden = Integer.toString(snapshot.size() - MAX_LINES);
			source.sendFeedback(() -> Text.translatable("bwg_terrain_ratio.command.more", hidden)
					.formatted(Formatting.DARK_GRAY), false);
		}
		return 1;
	}

	private static int reload(ServerCommandSource source) {
		RatioConfig config = RatioConfig.load(
				FabricLoader.getInstance().getConfigDir().resolve(RatioConfig.FILE_NAME),
				BwgTerrainRatio.LOGGER);
		BwgTerrainRatio.setConfig(config);
		RatioEngine.invalidate();

		source.sendFeedback(() -> Text.translatable("bwg_terrain_ratio.command.reloaded")
				.formatted(Formatting.YELLOW), false);
		return 1;
	}

	private static String percent(double value) {
		return String.format(Locale.ROOT, "%.1f%%", value * 100.0);
	}
}
