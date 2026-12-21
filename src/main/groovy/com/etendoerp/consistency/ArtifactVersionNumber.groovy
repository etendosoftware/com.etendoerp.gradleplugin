package com.etendoerp.consistency

/**
 * Version number used to compare Etendo artifacts.
 *
 * Replaces org.gradle.util.VersionNumber, which Gradle 9 removed. It keeps the same rules so
 * the consistency checks give the same results as before:
 * <ul>
 *   <li>Format: {@code <major>[.<minor>[.<micro>]][(.|-)<qualifier>]}. Missing parts are 0.</li>
 *   <li>Anything after the micro part that starts with '.' or '-' is the qualifier
 *       (e.g. 27.1.0.1795808091-SNAPSHOT has the qualifier "1795808091-SNAPSHOT").</li>
 *   <li>A string that doesn't match (or is empty) gives {@link #UNKNOWN} (0.0.0).</li>
 *   <li>Ordering: major, minor, micro, then the qualifier compared case-insensitively;
 *       a version without qualifier is higher than the same version with one.</li>
 * </ul>
 */
class ArtifactVersionNumber implements Comparable<ArtifactVersionNumber> {

    static final ArtifactVersionNumber UNKNOWN = new ArtifactVersionNumber(0, 0, 0, null)

    final int major
    final int minor
    final int micro
    final String qualifier

    private ArtifactVersionNumber(int major, int minor, int micro, String qualifier) {
        this.major = major
        this.minor = minor
        this.micro = micro
        this.qualifier = qualifier
    }

    /**
     * Parses a version string.
     * @throws NumberFormatException if a numeric part doesn't fit in an int (as the Gradle class did)
     */
    static ArtifactVersionNumber parse(String versionString) {
        if (versionString == null || versionString.isEmpty()) {
            return UNKNOWN
        }
        Scanner scanner = new Scanner(versionString)
        if (!scanner.hasDigit()) {
            return UNKNOWN
        }
        int major = scanner.scanDigit()
        int minor = 0
        int micro = 0
        if (scanner.isSeparatorAndDigit()) {
            scanner.skipSeparator()
            minor = scanner.scanDigit()
            if (scanner.isSeparatorAndDigit()) {
                scanner.skipSeparator()
                micro = scanner.scanDigit()
            }
        }
        if (scanner.isEnd()) {
            return new ArtifactVersionNumber(major, minor, micro, null)
        }
        if (scanner.isQualifier()) {
            scanner.skipSeparator()
            return new ArtifactVersionNumber(major, minor, micro, scanner.remainder())
        }
        return UNKNOWN
    }

    @Override
    int compareTo(ArtifactVersionNumber other) {
        if (major != other.major) {
            return major - other.major
        }
        if (minor != other.minor) {
            return minor - other.minor
        }
        if (micro != other.micro) {
            return micro - other.micro
        }
        return compareQualifiers(qualifier, other.qualifier)
    }

    private static int compareQualifiers(String a, String b) {
        if (a == null && b == null) {
            return 0
        }
        if (a == null) {
            return 1
        }
        if (b == null) {
            return -1
        }
        return a.toLowerCase(Locale.ROOT) <=> b.toLowerCase(Locale.ROOT)
    }

    @Override
    boolean equals(Object o) {
        if (!(o instanceof ArtifactVersionNumber)) {
            return false
        }
        ArtifactVersionNumber other = (ArtifactVersionNumber) o
        return major == other.major && minor == other.minor && micro == other.micro && qualifier == other.qualifier
    }

    @Override
    int hashCode() {
        return Objects.hash(major, minor, micro, qualifier)
    }

    @Override
    String toString() {
        return "${major}.${minor}.${micro}${qualifier != null ? '-' + qualifier : ''}"
    }

    private static class Scanner {
        private final String str
        private int pos = 0

        Scanner(String string) {
            this.str = string
        }

        boolean hasDigit() {
            return pos < str.length() && Character.isDigit(str.charAt(pos))
        }

        boolean isSeparatorAndDigit() {
            return pos < str.length() - 1 && str.charAt(pos) == ('.' as char) && Character.isDigit(str.charAt(pos + 1))
        }

        boolean isQualifier() {
            return pos < str.length() - 1 && (str.charAt(pos) == ('.' as char) || str.charAt(pos) == ('-' as char))
        }

        int scanDigit() {
            int start = pos
            while (hasDigit()) {
                pos++
            }
            return Integer.parseInt(str.substring(start, pos))
        }

        boolean isEnd() {
            return pos == str.length()
        }

        void skipSeparator() {
            pos++
        }

        String remainder() {
            return pos == str.length() ? null : str.substring(pos)
        }
    }
}
