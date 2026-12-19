package com.cardpricer.service;

import com.cardpricer.model.Finish;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * How one store's POS wants items described: where they are filed, how stock codes are spelled, and
 * how descriptions are written. {@link #OCC} is the profile the application always used. Saved
 * profiles are versioned; an approved trade keeps the files it was approved with.
 */
public record PosProfile(String name, int version, String department, String category, String taxCode,
                         String commaReplacement, boolean promoAliasing,
                         String foilLetter, String etchedLetter, String surgeLetter) {
    private static final Pattern LETTER = Pattern.compile("[A-Z]");
    private static final Pattern FIELD = Pattern.compile("[^\\p{Cntrl}\",]{1,20}");

    /** The U+0255 comma stand-in the OCC receiving POS requires. */
    public static final PosProfile OCC = new PosProfile("OCC", 1, "05", "5.2", "TAX", "ɕ", true, "F", "E", "S");

    public PosProfile {
        name = name == null ? "" : name.strip();
        if (name.isEmpty() || name.length() > 60) throw new IllegalArgumentException("Profile name must be 1 to 60 characters");
        if (version < 1) throw new IllegalArgumentException("Profile version must be at least 1");
        department = field("Department", department);
        category = field("Category", category);
        taxCode = field("Tax code", taxCode);
        commaReplacement = commaReplacement == null ? "" : commaReplacement;
        if (commaReplacement.codePointCount(0, commaReplacement.length()) > 1 || commaReplacement.matches("[\",\\p{Cntrl}]"))
            throw new IllegalArgumentException("Comma replacement must be empty or one character other than a comma or quote");
        for (String letter : new String[]{foilLetter, etchedLetter, surgeLetter})
            if (letter == null || !LETTER.matcher(letter).matches())
                throw new IllegalArgumentException("Finish letters must each be one capital letter A to Z");
        if (foilLetter.equals(etchedLetter) || foilLetter.equals(surgeLetter) || etchedLetter.equals(surgeLetter))
            throw new IllegalArgumentException("Foil, etched and surge need different letters");
    }

    private static String field(String label, String value) {
        String text = value == null ? "" : value.strip();
        if (!FIELD.matcher(text).matches())
            throw new IllegalArgumentException(label + " must be 1 to 20 characters without commas or quotes");
        return text;
    }

    /** The letter this profile appends to a stock code for the finish. */
    public String letter(Finish finish) {
        return switch (finish) {
            case NORMAL -> "";
            case FOIL -> foilLetter;
            case ETCHED -> etchedLetter;
            case SURGE -> surgeLetter;
        };
    }

    public PosProfile withVersion(int next) {
        return new PosProfile(name, next, department, category, taxCode, commaReplacement, promoAliasing,
                foilLetter, etchedLetter, surgeLetter);
    }

    /** Same settings, whatever the name or version. */
    public boolean sameSettings(PosProfile other) {
        return withVersion(1).equals(other.withVersion(1));
    }

    public JSONObject toJson() {
        return new JSONObject().put("schema", 1).put("name", name).put("version", version)
                .put("department", department).put("category", category).put("taxCode", taxCode)
                .put("commaReplacement", commaReplacement).put("promoAliasing", promoAliasing)
                .put("foilLetter", foilLetter).put("etchedLetter", etchedLetter).put("surgeLetter", surgeLetter);
    }

    /** Missing settings keep the OCC value, so a profile saved by an older release still loads. */
    public static PosProfile fromJson(JSONObject json) {
        return new PosProfile(json.optString("name", OCC.name), json.optInt("version", 1),
                json.optString("department", OCC.department), json.optString("category", OCC.category),
                json.optString("taxCode", OCC.taxCode), json.optString("commaReplacement", OCC.commaReplacement),
                json.optBoolean("promoAliasing", OCC.promoAliasing), json.optString("foilLetter", OCC.foilLetter),
                json.optString("etchedLetter", OCC.etchedLetter), json.optString("surgeLetter", OCC.surgeLetter));
    }
}
