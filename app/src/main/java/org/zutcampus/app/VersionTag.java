package org.zutcampus.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

record VersionTag(int major, int minor, int patch) implements Comparable<VersionTag> {
    private static final Pattern TAG = Pattern.compile("v?([0-9]{1,9})\\.([0-9]{1,9})\\.([0-9]{1,9})");

    static VersionTag parse(String value) {
        Matcher match = TAG.matcher(value);
        if (!match.matches()) throw new IllegalArgumentException("Expected a three-part version");
        return new VersionTag(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                Integer.parseInt(match.group(3)));
    }

    @Override
    public int compareTo(VersionTag other) {
        int majorComparison = Integer.compare(major, other.major);
        if (majorComparison != 0) return majorComparison;
        int minorComparison = Integer.compare(minor, other.minor);
        return minorComparison != 0 ? minorComparison : Integer.compare(patch, other.patch);
    }
}
