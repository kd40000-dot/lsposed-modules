package io.github.smartbookphrase;

/** Exact header-present layout shared by Smart Book 3.6 v3c and xm. */
public final class HeaderPolicy {
    private HeaderPolicy() {}
    public static int count(boolean hasDetails) { return hasDetails ? 3 : 2; }
    public static int type(int position) { return position == 0 ? 0 : position == 1 ? 1 : 2; }
}
