package com.bwgratio.core;

import com.bwgratio.BwgTerrainRatio;
import com.bwgratio.config.RatioConfig;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 比例换算核心。
 *
 * <p>TerraBlender 在 {@code terrablender.worldgen.noise.InitialLayer} 的构造方法里，
 * 把所有主世界 region 按 {@code getWeight()} 做成一张加权表，然后为每个坐标抽一个 region 下标，
 * 生成「唯一性噪声」。所以只要改权重，就能改面积占比。
 *
 * <p>这里把所有 region（BWG 的和非 BWG 的）一起重新分配到 {@code precision} 这个总量上：
 * <ul>
 *     <li>BWG 那一组拿 {@code share * precision}，组内按原有比例（或 per_region_weights）分；</li>
 *     <li>其它 region 拿剩下的，组内同样按原有比例分 —— 这样不会改变其它群系 mod 彼此之间的比例。</li>
 * </ul>
 */
public final class RatioEngine {

	private static final Map<String, Integer> ADJUSTED = new LinkedHashMap<>();
	private static final List<RegionWeight> SNAPSHOT = new ArrayList<>();

	private static volatile boolean computed;
	private static volatile boolean failed;
	private static volatile boolean loggedFailure;
	private static volatile double achievedShare = -1.0;
	private static volatile int achievedTotal;

	private RatioEngine() {
	}

	/** 一条权重记录，用于日志和 /bwgratio 命令展示。 */
	public record RegionWeight(String name, int original, int adjusted, boolean bwg) {

		public double share(int total) {
			return total <= 0 ? 0.0 : (double) adjusted / (double) total;
		}
	}

	/**
	 * 由 mixin 调用：返回这个 region 最终应该使用的权重。
	 */
	public static int effectiveWeight(Object region) {
		try {
			RatioConfig config = BwgTerrainRatio.config();
			if (!config.enabled) {
				return TbBridge.rawWeight(region);
			}

			ensureComputed();
			if (failed) {
				return TbBridge.rawWeight(region);
			}

			Integer adjusted = ADJUSTED.get(TbBridge.nameOf(region));
			return adjusted != null ? adjusted : TbBridge.rawWeight(region);
		} catch (Throwable throwable) {
			if (!loggedFailure) {
				loggedFailure = true;
				BwgTerrainRatio.LOGGER.error("计算地形比例时出错，已回退到原始权重", throwable);
			}
			try {
				return TbBridge.rawWeight(region);
			} catch (Throwable ignored) {
				return 0;
			}
		}
	}

	/** 配置变更后让下一次计算重新开始。 */
	public static synchronized void invalidate() {
		ADJUSTED.clear();
		SNAPSHOT.clear();
		computed = false;
		failed = false;
		loggedFailure = false;
		achievedShare = -1.0;
		achievedTotal = 0;
	}

	public static synchronized List<RegionWeight> snapshot() {
		return List.copyOf(SNAPSHOT);
	}

	/** 实际达成的 BWG 权重占比；-1 表示还没算出来。 */
	public static double achievedShare() {
		return achievedShare;
	}

	public static int achievedTotal() {
		return achievedTotal;
	}

	private static void ensureComputed() {
		if (computed || failed) {
			return;
		}
		synchronized (RatioEngine.class) {
			if (computed || failed) {
				return;
			}
			try {
				compute();
			} catch (Throwable throwable) {
				failed = true;
				if (!loggedFailure) {
					loggedFailure = true;
					BwgTerrainRatio.LOGGER.error("计算地形比例失败，本次保持原始权重", throwable);
				}
			}
		}
	}

	private static void compute() {
		Logger logger = BwgTerrainRatio.LOGGER;
		if (!TbBridge.prepare(logger)) {
			failed = true;
			return;
		}

		List<?> regions = TbBridge.overworldRegions();
		if (regions.isEmpty()) {
			logger.warn("TerraBlender 未注册任何主世界 region，无法控制比例");
			failed = true;
			return;
		}

		RatioConfig config = BwgTerrainRatio.config();
		double share = clamp01(config.bwgShare);
		int total = Math.max(100, config.precision);

		int size = regions.size();
		List<String> names = new ArrayList<>(size);
		List<Integer> weights = new ArrayList<>(size);
		boolean[] bwgFlags = new boolean[size];
		List<Integer> bwgIndices = new ArrayList<>();
		List<Integer> otherIndices = new ArrayList<>();

		for (int i = 0; i < size; i++) {
			Object region = regions.get(i);
			String name = TbBridge.nameOf(region);
			int weight = TbBridge.rawWeight(region);

			names.add(name);
			weights.add(weight);
			bwgFlags[i] = isBwgNamespace(name);
			if (weight > 0) {
				if (bwgFlags[i]) {
					bwgIndices.add(i);
				} else {
					otherIndices.add(i);
				}
			}
		}

		boolean hasBwg = !bwgIndices.isEmpty();
		boolean hasOthers = !otherIndices.isEmpty();
		int bwgBudget = 0;
		int otherBudget = 0;

		if (hasBwg && hasOthers) {
			bwgBudget = (int) Math.round(share * total);
			// 份额极小时也要留 1，否则 0.001 会变成完全没 BWG；份额极大时留 1 给原版。
			if (share > 0.0 && bwgBudget < 1) {
				bwgBudget = 1;
			}
			if (share < 1.0 && bwgBudget > total - 1) {
				bwgBudget = total - 1;
			}
			otherBudget = total - bwgBudget;
		} else if (hasBwg) {
			bwgBudget = total;
		} else {
			otherBudget = total;
		}

		int[] adjusted = new int[size];

		List<Double> bwgRelative = new ArrayList<>(bwgIndices.size());
		for (int index : bwgIndices) {
			bwgRelative.add(relativeBwgWeight(config, names.get(index), weights.get(index)));
		}
		int[] bwgSplit = apportion(bwgRelative, bwgBudget);
		for (int i = 0; i < bwgIndices.size(); i++) {
			adjusted[bwgIndices.get(i)] = bwgSplit[i];
		}

		List<Double> otherRelative = new ArrayList<>(otherIndices.size());
		for (int index : otherIndices) {
			otherRelative.add(weights.get(index).doubleValue());
		}
		int[] otherSplit = apportion(otherRelative, otherBudget);
		for (int i = 0; i < otherIndices.size(); i++) {
			adjusted[otherIndices.get(i)] = otherSplit[i];
		}

		ADJUSTED.clear();
		SNAPSHOT.clear();

		int sum = 0;
		int bwgSum = 0;
		for (int i = 0; i < size; i++) {
			int value = adjusted[i];
			SNAPSHOT.add(new RegionWeight(names.get(i), weights.get(i), value, bwgFlags[i]));
			ADJUSTED.put(names.get(i), value);
			sum += value;
			if (bwgFlags[i]) {
				bwgSum += value;
			}
		}

		achievedTotal = sum;
		achievedShare = sum <= 0 ? -1.0 : (double) bwgSum / (double) sum;
		computed = true;

		if (config.logWeights) {
			StringBuilder builder = new StringBuilder();
			builder.append("地形比例：目标 ").append(percent(share))
					.append(" / 实际 ").append(achievedShare < 0 ? "未生效" : percent(achievedShare))
					.append("（总权重 ").append(sum).append("）");
			for (RegionWeight region : SNAPSHOT) {
				builder.append("\n  ")
						.append(region.bwg() ? "[BWG ] " : "[其它] ")
						.append(region.name())
						.append(": ").append(region.original())
						.append(" -> ").append(region.adjusted());
			}
			logger.info(builder.toString());
		}
	}

	private static double relativeBwgWeight(RatioConfig config, String name, int original) {
		Double multiplier = config.perRegionMultipliers.get(name.toLowerCase(Locale.ROOT));
		if (multiplier != null && multiplier > 0.0) {
			return original * multiplier;
		}
		return original;
	}

	private static boolean isBwgNamespace(String name) {
		int separator = name.indexOf(':');
		String namespace = (separator < 0 ? name : name.substring(0, separator)).trim().toLowerCase(Locale.ROOT);
		return BwgTerrainRatio.config().namespaces.contains(namespace);
	}

	/**
	 * 按相对权重把 {@code budget} 分配到各个 region 上（最大余额法），
	 * 保证总和正好等于 budget，且预算够时权重非零的项至少拿到 1。
	 */
	private static int[] apportion(List<Double> relative, int budget) {
		int size = relative.size();
		int[] result = new int[size];
		if (size == 0 || budget <= 0) {
			return result;
		}

		double sum = 0.0;
		for (double value : relative) {
			if (value > 0.0) {
				sum += value;
			}
		}

		if (sum <= 0.0) {
			int base = budget / size;
			int left = budget % size;
			for (int i = 0; i < size; i++) {
				result[i] = base + (i < left ? 1 : 0);
			}
			return result;
		}

		double[] exact = new double[size];
		int used = 0;
		for (int i = 0; i < size; i++) {
			double value = Math.max(0.0, relative.get(i));
			exact[i] = value / sum * budget;
			result[i] = (int) Math.floor(exact[i]);
			used += result[i];
		}

		int remainder = budget - used;
		Integer[] order = new Integer[size];
		for (int i = 0; i < size; i++) {
			order[i] = i;
		}
		Arrays.sort(order, (a, b) -> Double.compare(exact[b] - Math.floor(exact[b]), exact[a] - Math.floor(exact[a])));
		for (int i = 0; i < remainder && i < size; i++) {
			result[order[i]]++;
		}

		// 预算够分时，别让本该有份的 region 被四舍五入成 0
		if (budget >= size) {
			for (int i = 0; i < size; i++) {
				if (result[i] == 0 && relative.get(i) > 0.0) {
					for (int j = 0; j < size; j++) {
						if (result[j] > 1) {
							result[j]--;
							result[i]++;
							break;
						}
					}
				}
			}
		}
		return result;
	}

	private static double clamp01(double value) {
		if (!Double.isFinite(value)) {
			return 0.3;
		}
		return Math.max(0.0, Math.min(1.0, value));
	}

	private static String percent(double value) {
		return String.format(Locale.ROOT, "%.1f%%", value * 100.0);
	}
}
