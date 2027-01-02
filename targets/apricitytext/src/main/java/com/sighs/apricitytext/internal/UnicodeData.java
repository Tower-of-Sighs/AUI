package com.sighs.apricitytext.internal;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** Immutable, interned UCD properties. See tools/generate_unicode.py for the file format. */
final class UnicodeData {
    static final String VERSION = "17.0.0";
    static final UnicodeData INSTANCE = load();

    enum Gcb { Other, CR, LF, Control, Extend, ZWJ, Regional_Indicator, Prepend, SpacingMark, L, V, T, LV, LVT }
    enum InCb { None, Consonant, Linker, Extend }
    enum Wb {
        Other, CR, LF, Newline, Extend, ZWJ, Format, Regional_Indicator, Katakana, Hebrew_Letter,
        ALetter, Single_Quote, Double_Quote, MidNumLet, MidLetter, MidNum, Numeric, ExtendNumLet, WSegSpace
    }
    enum Lb {
        AI, AK, AL, AP, AS, B2, BA, BB, BK, CB, CJ, CL, CM, CP, CR, EB, EM, EX, GL, H2, H3, HH, HL, HY,
        ID, IN, IS, JL, JT, JV, LF, NL, NS, NU, OP, PO, PR, QU, RI, SA, SG, SP, SY, VF, VI, WJ, XX, ZW, ZWJ
    }
    enum Category { Other, Pi, Pf, Mn, Mc, Cn }

    record Props(Gcb grapheme, Wb word, Lb line, InCb indic, Category category,
                 boolean eastAsian, boolean pictographic) {
        Lb resolvedLine() {
            // LB1. No language-specific dictionary is active in the default profile.
            return switch (line) {
                case AI, SG, XX -> Lb.AL;
                case SA -> category == Category.Mn || category == Category.Mc ? Lb.CM : Lb.AL;
                case CJ -> Lb.NS;
                default -> line;
            };
        }
    }

    private final int[] starts;
    private final Props[] ranges;

    private UnicodeData(DataInputStream in) throws IOException {
        byte[] header = ("ATU1" + VERSION + "\0").getBytes(StandardCharsets.US_ASCII);
        if (!Arrays.equals(header, in.readNBytes(header.length))) throw new IOException("Wrong AT Unicode version");
        Props[] dictionary = new Props[in.readUnsignedShort()];
        for (int i = 0; i < dictionary.length; i++) {
            dictionary[i] = new Props(Gcb.valueOf(in.readUTF()), Wb.valueOf(in.readUTF()), Lb.valueOf(in.readUTF()),
                    InCb.valueOf(in.readUTF()), Category.valueOf(in.readUTF()), in.readBoolean(), in.readBoolean());
        }
        int count = in.readInt();
        if (count <= 0 || count > 0x110000) throw new IOException("Invalid UCD range count");
        starts = new int[count];
        ranges = new Props[count];
        for (int i = 0; i < count; i++) {
            starts[i] = in.readInt();
            int index = in.readUnsignedShort();
            if ((i == 0 ? starts[i] != 0 : starts[i] <= starts[i - 1]) || index >= dictionary.length) {
                throw new IOException("Invalid UCD range " + i);
            }
            ranges[i] = dictionary[index];
        }
        if (in.read() != -1) throw new IOException("Trailing UCD data");
    }

    Props get(int cp) {
        int i = Arrays.binarySearch(starts, cp);
        return ranges[i < 0 ? -i - 2 : i];
    }

    private static UnicodeData load() {
        try (InputStream resource = UnicodeData.class.getResourceAsStream("/com/sighs/apricitytext/unicode.bin")) {
            if (resource == null) throw new IOException("Missing AT Unicode data " + VERSION);
            byte[] bytes = resource.readAllBytes();
            int length = bytes.length - 32;
            if (length < 0) throw new IOException("Truncated AT Unicode data");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes, 0, length);
            if (!MessageDigest.isEqual(digest.digest(), Arrays.copyOfRange(bytes, length, bytes.length))) {
                throw new IOException("AT Unicode data checksum mismatch");
            }
            return new UnicodeData(new DataInputStream(new ByteArrayInputStream(bytes, 0, length)));
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
