package eppic.commons.util;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The chain names of entries with NCS operators (mostly viral capsids). BioJava names the copies made by the
 * operators with the original chain name, the operator identifier and "n", e.g. C5n for the copy of chain C by
 * operator 5.
 */
public class NcsChainNames {

    private static final Pattern NCS_SUFFIX_REGEX = Pattern.compile("\\d+n");
    /**
     * An NCS chain name whose original chain name has letters only, so that where it ends is clear
     */
    private static final Pattern NCS_CHAIN_NAME_REGEX = Pattern.compile("([A-Za-z]+)(\\d+n)");

    private NcsChainNames() {}

    /**
     * The original chain name of an NCS copy (e.g. C for C5n), or the given name if it isn't one.
     * Chain names can have digits, as in many virus capsids: 312n is either chain 3 with operator 12 or chain 31 with
     * operator 2, so the names of the asymmetric unit chains are needed to tell.
     * @param chainName the chain name
     * @param auChainNames the names of the chains in the asymmetric unit, empty if not known
     * @return the original chain name
     * @throws IllegalArgumentException if more than one asymmetric unit chain fits
     */
    public static String getOriginalChainName(String chainName, Set<String> auChainNames) {
        if (chainName.length() > 2 && chainName.endsWith("n") && !auChainNames.contains(chainName)) {
            List<String> originals = auChainNames.stream()
                    .filter(name -> chainName.startsWith(name)
                            && NCS_SUFFIX_REGEX.matcher(chainName.substring(name.length())).matches())
                    .sorted().toList();
            if (originals.size() > 1) {
                throw new IllegalArgumentException("NCS chain name " + chainName + " is ambiguous, it could be a copy of any of chains " + originals);
            }
            if (originals.size() == 1) {
                return originals.get(0);
            }
            Matcher m = NCS_CHAIN_NAME_REGEX.matcher(chainName);
            if (m.matches()) {
                return m.group(1);
            }
        }
        return chainName;
    }
}
