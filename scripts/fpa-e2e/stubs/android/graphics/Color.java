package android.graphics;
public class Color { public static int parseColor(String s) { String h = s.substring(1); if (h.length() <= 4) { StringBuilder b = new StringBuilder(); for (char c : h.toCharArray()) b.append(c).append(c); h = b.toString(); } long v = Long.parseLong(h, 16); if (h.length() == 6) v |= 0xFF000000L; return (int) v; } }
