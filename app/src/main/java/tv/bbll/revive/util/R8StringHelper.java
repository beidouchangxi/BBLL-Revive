package tv.bbll.revive.util;

import java.util.HashMap;
import java.util.List;

/**
 * Pure-Java replacements for R8-outlined string/hashCode helper methods
 * originally emitted into androidx.privacysandbox.ads.adservices.java.internal.a.
 */
public final class R8StringHelper {
    private R8StringHelper() {}

    public static int j(String str, int i4, int i7) {
        return (str.hashCode() + i4) * i7;
    }

    public static String m(String str, int i4, int i7, String str2) {
        return str + i4 + str2 + i7;
    }

    public static String n(String str, int i4, String str2) {
        return str + i4 + str2;
    }

    public static String o(String str, long j7) {
        return str + j7;
    }

    public static String q(String str, String str2, String str3) {
        return str + str2 + str3;
    }

    public static String r(StringBuilder sb, int i4, char c8) {
        sb.append(i4);
        sb.append(c8);
        return sb.toString();
    }

    public static String s(StringBuilder sb, long j7, String str) {
        sb.append(j7);
        sb.append(str);
        return sb.toString();
    }

    public static String t(StringBuilder sb, String str, String str2) {
        sb.append(str);
        sb.append(str2);
        return sb.toString();
    }

    public static String u(StringBuilder sb, List<?> list, char c8) {
        sb.append(list);
        sb.append(c8);
        return sb.toString();
    }

    public static StringBuilder v(String str, int i4, String str2) {
        StringBuilder sb = new StringBuilder(str);
        sb.append(i4);
        sb.append(str2);
        return sb;
    }

    public static StringBuilder w(String str, String str2, String str3) {
        StringBuilder sb = new StringBuilder(str);
        sb.append(str2);
        sb.append(str3);
        return sb;
    }

    public static boolean contains(String str, CharSequence sub) {
        return str != null && sub != null && str.contains(sub);
    }

    public static void z(int i4, HashMap<String, Integer> map, String str, int i7, String str2) {
        map.put(str, i4);
        map.put(str2, i7);
    }
}
