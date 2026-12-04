package eppic.model.db;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Arrays;

/**
 * The residue-residue contacts of one interface, as needed to compare interfaces with the
 * contact overlap score. Only the representative interface of each interface cluster has
 * one, as all interfaces in a cluster are equivalent.
 * <p>
 * A contact is a pair of residues, one per chain, with any pair of their atoms within the
 * interface distance cutoff. A residue is its 1-based index in the SEQRES sequence of its
 * entity (i.e. the mmCIF label_seq_id), the first one of the pair in chain1 of the
 * {@link InterfaceDB}, the second one in chain2. Contacts with residues that are not in a
 * SEQRES sequence (non-polymer groups) are not kept.
 * <p>
 * The contacts are packed into a byte array, see {@link #pack(int[][])} for the format.
 */
@Table(name="InterfaceContacts",
        indexes = @Index(name = "entryId-interfId_idx", columnList = "entryId,interfaceId", unique = true))
public class InterfaceContactsDB implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * The width in bytes of each residue index when all of them fit in an unsigned 16 bit int
     */
    public static final int NARROW_WIDTH = 2;
    /**
     * The width in bytes of each residue index when some of them don't fit in 16 bits
     */
    public static final int WIDE_WIDTH = 4;

    private static final int MAX_NARROW_INDEX = 0xFFFF;

    /**
     * A unique across db identifier for the entry: for precomputed PDB entries it will be the PDB id, for
     * user jobs from files it will be a randomly generated alphanumerical string.
     */
    private String entryId;
    private int interfaceId;
    private int interfaceClusterId;

    /**
     * The packed contacts, see {@link #pack(int[][])}
     */
    private byte[] contacts;

    public InterfaceContactsDB() {
    }

    public InterfaceContactsDB(String entryId, int interfaceId, int interfaceClusterId, int[][] contacts) {
        this.entryId = entryId;
        this.interfaceId = interfaceId;
        this.interfaceClusterId = interfaceClusterId;
        this.contacts = pack(contacts);
    }

    public String getEntryId() {
        return entryId;
    }

    public void setEntryId(String entryId) {
        this.entryId = entryId;
    }

    public int getInterfaceId() {
        return interfaceId;
    }

    public void setInterfaceId(int interfaceId) {
        this.interfaceId = interfaceId;
    }

    public int getInterfaceClusterId() {
        return interfaceClusterId;
    }

    public void setInterfaceClusterId(int interfaceClusterId) {
        this.interfaceClusterId = interfaceClusterId;
    }

    /**
     * @return the packed contacts, see {@link #pack(int[][])}
     */
    public byte[] getContacts() {
        return contacts;
    }

    public void setContacts(byte[] contacts) {
        this.contacts = contacts;
    }

    /**
     * @return the contacts as pairs {first residue index, second residue index}, see {@link #unpack(byte[])}
     */
    @JsonIgnore
    public int[][] getContactPairs() {
        return unpack(contacts);
    }

    /**
     * Packs contacts into bytes. The format is:
     * <ul>
     * <li>1 byte: the width w in bytes of each residue index, {@value #NARROW_WIDTH} if all
     * indices are at most 65535 (any real entity), {@value #WIDE_WIDTH} otherwise</li>
     * <li>then per contact, 2*w bytes: the first and the second residue index, as unsigned
     * big-endian ints of width w</li>
     * </ul>
     * Contacts are sorted by first index then second index, and duplicates removed. So
     * a typical contact takes 4 bytes, and an interface a few hundred.
     * @param contacts pairs of residue indices, each {first, second}, all of them positive
     * @return the packed bytes
     * @throws IllegalArgumentException if a contact isn't a pair of positive indices
     */
    public static byte[] pack(int[][] contacts) {
        int[][] sorted = contacts.clone();
        int max = 0;
        for (int[] contact : sorted) {
            if (contact.length != 2 || contact[0] < 1 || contact[1] < 1) {
                throw new IllegalArgumentException("A contact must be a pair of positive residue indices, got " + Arrays.toString(contact));
            }
            max = Math.max(max, Math.max(contact[0], contact[1]));
        }
        Arrays.sort(sorted, (a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        int width = max <= MAX_NARROW_INDEX ? NARROW_WIDTH : WIDE_WIDTH;

        int numUnique = 0;
        for (int i = 0; i < sorted.length; i++) {
            if (i == 0 || !Arrays.equals(sorted[i], sorted[i - 1])) numUnique++;
        }
        byte[] bytes = new byte[1 + numUnique * 2 * width];
        bytes[0] = (byte) width;
        int pos = 1;
        for (int i = 0; i < sorted.length; i++) {
            if (i > 0 && Arrays.equals(sorted[i], sorted[i - 1])) continue;
            pos = putIndex(bytes, pos, sorted[i][0], width);
            pos = putIndex(bytes, pos, sorted[i][1], width);
        }
        return bytes;
    }

    /**
     * Unpacks contacts packed with {@link #pack(int[][])}
     * @param bytes the packed contacts
     * @return the contacts as pairs {first residue index, second residue index}, sorted by
     * first then second index. Empty if bytes is null.
     * @throws IllegalArgumentException if the bytes are not in the expected format
     */
    public static int[][] unpack(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return new int[0][];
        int width = bytes[0];
        if ((width != NARROW_WIDTH && width != WIDE_WIDTH) || (bytes.length - 1) % (2 * width) != 0) {
            throw new IllegalArgumentException("Packed contacts of unexpected format: width " + width + ", length " + bytes.length);
        }
        int[][] contacts = new int[(bytes.length - 1) / (2 * width)][];
        int pos = 1;
        for (int i = 0; i < contacts.length; i++) {
            contacts[i] = new int[] {getIndex(bytes, pos, width), getIndex(bytes, pos + width, width)};
            pos += 2 * width;
        }
        return contacts;
    }

    private static int putIndex(byte[] bytes, int pos, int index, int width) {
        for (int shift = (width - 1) * 8; shift >= 0; shift -= 8) {
            bytes[pos++] = (byte) (index >>> shift);
        }
        return pos;
    }

    private static int getIndex(byte[] bytes, int pos, int width) {
        int index = 0;
        for (int i = 0; i < width; i++) {
            index = (index << 8) | (bytes[pos + i] & 0xFF);
        }
        return index;
    }
}
