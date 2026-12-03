package cz.technecium.openchessdb.db.index;

import java.util.Arrays;

final class IntList {
    int[] a = new int[16];
    int n;

    void add(int v) {
        if (n == a.length) {
            a = Arrays.copyOf(a, n * 2);
        }
        a[n++] = v;
    }
}
