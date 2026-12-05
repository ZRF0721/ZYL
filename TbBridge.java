package com.bwgratio.core;

import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/**
 * 对 TerraBlender 的最小反射桥。
 *
 * <p>这里刻意不在编译期依赖 TerraBlender 的 jar：
 * 本模组只需要它三个东西 —— {@code Regions.get(RegionType)}、{@code Region#getName()}、
 * {@code Region#weight} 字段。用反射拿，好处是构建工程时不用额外去配 TerraBlender 的 maven 仓库，
 * 坏处是 TerraBlender 大改内部结构时需要跟着改这里（也只影响这一个类）。
 */
public final class TbBridge {

	private static final String REGION_CLASS = "terrablender.api.Region";
	private static final String REGIONS_CLASS = "terrablender.api.Regions";
	private static final String REGION_TYPE_CLASS = "terrablender.api.RegionType";

	private static boolean prepared;
	private static boolean available;

	private static Method regionsGet;
	private static Object overworldType;
	private static Method regionGetName;
	private static Field regionWeight;

	private TbBridge() {
	}

	/**
	 * 解析一次反射句柄。
	 *
	 * @return 是否可用
	 */
	public static synchronized boolean prepare(Logger logger) {
		if (prepared) {
			return available;
		}
		prepared = true;

		try {
			ClassLoader loader = TbBridge.class.getClassLoader();
			Class<?> regionClass = Class.forName(REGION_CLASS, true, loader);
			Class<?> regionsClass = Class.forName(REGIONS_CLASS, true, loader);
			Class<?> regionTypeClass = Class.forName(REGION_TYPE_CLASS, true, loader);

			Object foundOverworld = null;
			Object[] constants = regionTypeClass.getEnumConstants();
			if (constants != null) {
				for (Object constant : constants) {
					if (constant instanceof Enum<?> enumConstant && "OVERWORLD".equals(enumConstant.name())) {
						foundOverworld = constant;
						break;
					}
				}
			}
			if (foundOverworld == null) {
				throw new IllegalStateException("RegionType.OVERWORLD 不存在");
			}

			Method get = regionsClass.getMethod("get", regionTypeClass);
			Method getName = regionClass.getMethod("getName");
			Field weight = regionClass.getDeclaredField("weight");
			weight.setAccessible(true);

			overworldType = foundOverworld;
			regionsGet = get;
			regionGetName = getName;
			regionWeight = weight;
			available = true;
			return true;
		} catch (Throwable throwable) {
			available = false;
			logger.error("无法与 TerraBlender 对接，本模组不会生效（请确认装有 TerraBlender 3.0.1.x）", throwable);
			return false;
		}
	}

	/** 主世界已注册的全部 region（含原版 minecraft:overworld）。 */
	public static List<?> overworldRegions() {
		if (!available) {
			return Collections.emptyList();
		}
		try {
			Object result = regionsGet.invoke(null, overworldType);
			if (result instanceof List<?> list) {
				return list;
			}
		} catch (Throwable ignored) {
			// 交给上层回退到原始权重
		}
		return Collections.emptyList();
	}

	/** region 名，形如 biomeswevegone:region_0。 */
	public static String nameOf(Object region) {
		try {
			Object name = regionGetName.invoke(region);
			return name == null ? "" : name.toString();
		} catch (Throwable ignored) {
			return "";
		}
	}

	/** 读 private 字段 weight，绕开 getWeight() 以免在被 mixin 拦截时递归。 */
	public static int rawWeight(Object region) {
		try {
			return regionWeight.getInt(region);
		} catch (Throwable ignored) {
			return 0;
		}
	}
}
