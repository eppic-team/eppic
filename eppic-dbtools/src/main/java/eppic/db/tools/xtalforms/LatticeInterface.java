package eppic.db.tools.xtalforms;

import java.util.Arrays;

/**
 * An interface cluster of an entry, through its representative interface, with its contacts
 * mapped to the reference sequences of the sequence identity groups of its two chains. That
 * makes interfaces of different entries comparable: two interfaces are the same if their chains
 * are in the same groups and they share most of their contacts (the contact overlap score).
 * <p>
 * The interface is oriented canonically: the chain with the lower group id first. So two hetero
 * interfaces are compared in one direction only. Homo interfaces (both chains in the same group)
 * are compared in both, as their contacts can be in either order.
 */
public final class LatticeInterface {

    private final String entryId;
    private final int interfaceClusterId;
    private final int interfaceId;
    private final double area;
    private final String firstGroup;
    private final String secondGroup;
    private final long[] contacts;
    private final long[] invertedContacts;
    private final int size;

    /**
     * @param entryId the entry
     * @param interfaceClusterId the id of the interface cluster in the entry
     * @param interfaceId the id of the representative interface of the cluster
     * @param area the area of the interface cluster
     * @param firstGroup the group of the first chain, null if it has none (e.g. not a protein)
     * @param secondGroup the group of the second chain, null if it has none
     * @param mappedPairs contacts as pairs of reference positions {first chain, second chain},
     * only those with both residues aligned to the reference
     * @param size the number of contacts, including those with residues that are not aligned
     * to the reference, which count but can't match
     */
    public LatticeInterface(String entryId, int interfaceClusterId, int interfaceId, double area,
                            String firstGroup, String secondGroup, int[][] mappedPairs, int size) {
        this.entryId = entryId;
        this.interfaceClusterId = interfaceClusterId;
        this.interfaceId = interfaceId;
        this.area = area;
        this.size = size;
        boolean swap = firstGroup != null && secondGroup != null && firstGroup.compareTo(secondGroup) > 0;
        this.firstGroup = swap ? secondGroup : firstGroup;
        this.secondGroup = swap ? firstGroup : secondGroup;
        this.contacts = encode(mappedPairs, swap);
        this.invertedContacts = isHomo() ? encode(mappedPairs, !swap) : null;
    }

    public String getEntryId() {
        return entryId;
    }

    public int getInterfaceClusterId() {
        return interfaceClusterId;
    }

    public int getInterfaceId() {
        return interfaceId;
    }

    public double getArea() {
        return area;
    }

    public String getFirstGroup() {
        return firstGroup;
    }

    public String getSecondGroup() {
        return secondGroup;
    }

    /**
     * @return the number of contacts, including those that can't match because a residue is not aligned
     */
    public int size() {
        return size;
    }

    /**
     * @return true if both chains are in a group, which interfaces must be to be compared
     */
    public boolean isComparable() {
        return firstGroup != null && secondGroup != null;
    }

    public boolean isHomo() {
        return isComparable() && firstGroup.equals(secondGroup);
    }

    /**
     * @return true if both have the same chain content, i.e. their chains are in the same groups
     */
    public boolean isSameContent(LatticeInterface other) {
        return isComparable() && other.isComparable()
                && firstGroup.equals(other.firstGroup) && secondGroup.equals(other.secondGroup);
    }

    /**
     * The contact overlap score, the Sørensen–Dice index of the 2 sets of contacts:
     * 2 * shared contacts / (contacts of this + contacts of other). For homo interfaces it's the
     * maximum of comparing directly and with the other's contacts inverted.
     * @return the score, 0 if the interfaces don't have the same chain content
     */
    public double getContactOverlapScore(LatticeInterface other) {
        if (!isSameContent(other) || size + other.size == 0) {
            return 0;
        }
        int common = intersectionSize(contacts, other.contacts);
        if (isHomo()) {
            common = Math.max(common, intersectionSize(contacts, other.invertedContacts));
        }
        return 2.0 * common / (size + other.size);
    }

    @Override
    public String toString() {
        return entryId + "-" + interfaceClusterId;
    }

    private static long[] encode(int[][] pairs, boolean invert) {
        long[] encoded = new long[pairs.length];
        for (int i = 0; i < pairs.length; i++) {
            int a = invert ? pairs[i][1] : pairs[i][0];
            int b = invert ? pairs[i][0] : pairs[i][1];
            encoded[i] = ((long) a << 32) | (b & 0xFFFFFFFFL);
        }
        Arrays.sort(encoded);
        // different residues can map to the same reference position only if the input is broken,
        // but a set must not have duplicates for the score to stay within [0, 1]
        int unique = 0;
        for (int i = 0; i < encoded.length; i++) {
            if (i == 0 || encoded[i] != encoded[i - 1]) encoded[unique++] = encoded[i];
        }
        return unique == encoded.length ? encoded : Arrays.copyOf(encoded, unique);
    }

    /**
     * @return the number of values in both sorted arrays
     */
    static int intersectionSize(long[] a, long[] b) {
        int i = 0, j = 0, common = 0;
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                common++;
                i++;
                j++;
            } else if (a[i] < b[j]) {
                i++;
            } else {
                j++;
            }
        }
        return common;
    }
}
