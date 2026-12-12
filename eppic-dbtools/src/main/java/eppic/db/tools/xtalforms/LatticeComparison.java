package eppic.db.tools.xtalforms;

import java.util.ArrayList;
import java.util.List;

/**
 * The comparison of the lattices of 2 entries: all against all of their interfaces above a
 * minimum area, with the contact overlap score.
 * <p>
 * The lattice overlap score from A to B is the fraction of the interfaces of A that match (score
 * above the cutoff) some interface of B. The 2 entries are in the same crystal form if the
 * average of both directions is high.
 */
public final class LatticeComparison {

    private final LatticeEntry first;
    private final LatticeEntry second;
    private final List<LatticeInterface> firstInterfaces;
    private final List<LatticeInterface> secondInterfaces;
    private final double[][] scores;
    private final double coCutoff;

    /**
     * @param first an entry
     * @param second another entry, or the same one
     * @param minArea interfaces with area not above this are not compared
     * @param coCutoff contact overlap score above which 2 interfaces match
     */
    public LatticeComparison(LatticeEntry first, LatticeEntry second, double minArea, double coCutoff) {
        this.first = first;
        this.second = second;
        this.coCutoff = coCutoff;
        this.firstInterfaces = first.getInterfaces(minArea);
        this.secondInterfaces = second.getInterfaces(minArea);
        this.scores = new double[firstInterfaces.size()][secondInterfaces.size()];
        for (int i = 0; i < firstInterfaces.size(); i++) {
            for (int j = 0; j < secondInterfaces.size(); j++) {
                scores[i][j] = firstInterfaces.get(i).getContactOverlapScore(secondInterfaces.get(j));
            }
        }
    }

    public LatticeEntry getFirst() {
        return first;
    }

    public LatticeEntry getSecond() {
        return second;
    }

    /**
     * @return the interfaces of the first entry that were compared, the rows of {@link #getScores()}
     */
    public List<LatticeInterface> getFirstInterfaces() {
        return firstInterfaces;
    }

    /**
     * @return the interfaces of the second entry that were compared, the columns of {@link #getScores()}
     */
    public List<LatticeInterface> getSecondInterfaces() {
        return secondInterfaces;
    }

    /**
     * @return the contact overlap scores of all pairs of interfaces
     */
    public double[][] getScores() {
        return scores;
    }

    /**
     * @return the fraction of the interfaces of the first entry that match some of the second, 0 if it has none
     */
    public double getFirstToSecond() {
        int matched = 0;
        for (double[] row : scores) {
            for (double score : row) {
                if (score > coCutoff) {
                    matched++;
                    break;
                }
            }
        }
        return firstInterfaces.isEmpty() ? 0 : (double) matched / firstInterfaces.size();
    }

    /**
     * @return the fraction of the interfaces of the second entry that match some of the first, 0 if it has none
     */
    public double getSecondToFirst() {
        int matched = 0;
        for (int j = 0; j < secondInterfaces.size(); j++) {
            for (double[] row : scores) {
                if (row[j] > coCutoff) {
                    matched++;
                    break;
                }
            }
        }
        return secondInterfaces.isEmpty() ? 0 : (double) matched / secondInterfaces.size();
    }

    /**
     * @return the lattice overlap score: the average of both directions
     */
    public double getLatticeOverlapScore() {
        return (getFirstToSecond() + getSecondToFirst()) / 2;
    }

    /**
     * @return the pairs of interfaces that match, i.e. with contact overlap score above the cutoff
     */
    public List<LatticeInterface[]> getMatches() {
        List<LatticeInterface[]> matches = new ArrayList<>();
        for (int i = 0; i < firstInterfaces.size(); i++) {
            for (int j = 0; j < secondInterfaces.size(); j++) {
                if (scores[i][j] > coCutoff) {
                    matches.add(new LatticeInterface[] {firstInterfaces.get(i), secondInterfaces.get(j)});
                }
            }
        }
        return matches;
    }
}
