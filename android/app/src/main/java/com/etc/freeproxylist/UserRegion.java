package com.etc.freeproxylist;

import android.content.Context;
import android.telephony.TelephonyManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 判断用户所在国家/地区，并给出附近地区代码列表，
 * 供「自动选最近节点」优先扫描本地区与邻近地区节点。
 */
public final class UserRegion {

    private static final Set<String> APAC = set(
            "CN", "HK", "TW", "MO", "JP", "KR", "SG", "MY", "TH", "VN", "PH", "ID",
            "IN", "PK", "BD", "LK", "NP", "KH", "LA", "MM", "MN", "BN", "AU", "NZ");
    private static final Set<String> EUROPE = set(
            "GB", "IE", "FR", "DE", "NL", "BE", "LU", "CH", "AT", "ES", "PT", "IT",
            "SE", "NO", "DK", "FI", "IS", "PL", "CZ", "SK", "HU", "RO", "BG", "GR",
            "HR", "SI", "RS", "UA", "BY", "LT", "LV", "EE", "MD", "AL", "MK", "BA", "ME");
    private static final Set<String> NORTH_AMERICA = set("US", "CA", "MX");
    private static final Set<String> SOUTH_AMERICA = set(
            "BR", "AR", "CL", "CO", "PE", "VE", "EC", "BO", "PY", "UY", "GY", "SR");
    private static final Set<String> MIDDLE_EAST = set(
            "AE", "SA", "QA", "KW", "BH", "OM", "IL", "JO", "LB", "TR", "IR", "IQ", "SY", "YE");
    private static final Set<String> AFRICA = set(
            "ZA", "EG", "MA", "DZ", "TN", "LY", "NG", "KE", "GH", "TZ", "UG", "ET", "SN", "CI", "CM");

    private static final Set<String> CHINA_NEARBY = set(
            "HK", "TW", "MO", "JP", "KR", "SG", "MY", "TH", "VN", "PH", "ID",
            "KH", "LA", "MM", "MN", "IN", "PK", "BD", "LK", "NP");

    private UserRegion() {
    }

    private static Set<String> set(String... values) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(values)));
    }

    static boolean isValidCountryCode(String value) {
        if (value == null) return false;
        String v = value.trim().toUpperCase(Locale.ROOT);
        if (v.length() != 2) return false;
        if ("ZZ".equals(v) || "00".equals(v) || "XX".equals(v)) return false;
        return v.charAt(0) >= 'A' && v.charAt(0) <= 'Z'
                && v.charAt(1) >= 'A' && v.charAt(1) <= 'Z';
    }

    /** 优先使用运营商网络国家码，其次系统语言地区，最后回退 CN。 */
    public static String detectCountry(Context context) {
        if (context != null) {
            try {
                TelephonyManager tm = (TelephonyManager) context.getApplicationContext()
                        .getSystemService(Context.TELEPHONY_SERVICE);
                if (tm != null) {
                    String iso = tm.getNetworkCountryIso();
                    if (isValidCountryCode(iso)) return iso.trim().toUpperCase(Locale.ROOT);
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            String loc = Locale.getDefault().getCountry();
            if (isValidCountryCode(loc)) return loc.trim().toUpperCase(Locale.ROOT);
        } catch (Throwable ignored) {
        }
        return "CN";
    }

    /** 返回与用户所在国家/地区网络距离较近的地区代码集合（不含国家自身）。 */
    public static Set<String> nearbyCountries(String countryCode) {
        if (!isValidCountryCode(countryCode)) return Collections.emptySet();
        String cc = countryCode.trim().toUpperCase(Locale.ROOT);
        if ("CN".equals(cc)) return CHINA_NEARBY;
        Set<String> region = regionOf(cc);
        if (region == null) return Collections.emptySet();
        Set<String> out = new HashSet<>(region);
        out.remove(cc);
        return out;
    }

    private static Set<String> regionOf(String cc) {
        if (APAC.contains(cc)) return APAC;
        if (EUROPE.contains(cc)) return EUROPE;
        if (NORTH_AMERICA.contains(cc)) return NORTH_AMERICA;
        if (SOUTH_AMERICA.contains(cc)) return SOUTH_AMERICA;
        if (MIDDLE_EAST.contains(cc)) return MIDDLE_EAST;
        if (AFRICA.contains(cc)) return AFRICA;
        return null;
    }
}