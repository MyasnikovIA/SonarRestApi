package ru.miacomsoft.sonar_gui.common;

import java.io.InputStream;
import java.util.Properties;

/**
 * Утилита для получения версии приложения и даты сборки.
 * Читает данные из version.properties, который генерируется Maven.
 */
public final class VersionUtil {

    private static final String FALLBACK_VERSION = "dev";
    private static final String FALLBACK_DATE    = "unknown";

    private static String version;
    private static String buildDate;
    private static boolean loaded = false;

    private VersionUtil() {}

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;

        version   = FALLBACK_VERSION;
        buildDate = FALLBACK_DATE;

        try (InputStream is = VersionUtil.class.getResourceAsStream("/version.properties")) {
            if (is != null) {
                Properties props = new Properties();
                props.load(is);
                String v = props.getProperty("app.version");
                String d = props.getProperty("app.buildDate");
                if (v != null && !v.isBlank()) version = v.trim();
                if (d != null && !d.isBlank()) buildDate = d.trim();
            }
        } catch (Exception ignored) {
            // остаёмся с fallback
        }
    }

    public static String getVersion() {
        load();
        return version;
    }

    public static String getBuildDate() {
        load();
        return buildDate;
    }

    public static String getTitleSuffix() {
        load();
        if (FALLBACK_VERSION.equals(version) && FALLBACK_DATE.equals(buildDate)) {
            return ""; // Если файла нет (например, запуск из IDEA без Maven), не засоряем заголовок
        }
        StringBuilder sb = new StringBuilder();
        sb.append(" · v").append(version);
        if (!FALLBACK_DATE.equals(buildDate)) {
            sb.append(" · собрано ").append(buildDate);
        }
        return sb.toString();
    }
}