package com.historytalk.utils;

import java.text.Normalizer;
import java.util.Locale;

/** One spelling for names that must be unique, so stray spaces, case or Unicode form cannot hide a duplicate. */
public final class ContentNames {

    private ContentNames() {
    }

    /** The name as it should be stored: composed Unicode (NFC), trimmed, inner whitespace collapsed. */
    public static String clean(String name) {
        return name == null ? null
                : Normalizer.normalize(name, Normalizer.Form.NFC).replaceAll("[\\s\\u00A0]+", " ").trim();
    }

    public static boolean same(String a, String b) {
        return a != null && b != null
                && clean(a).toLowerCase(Locale.ROOT).equals(clean(b).toLowerCase(Locale.ROOT));
    }
}
