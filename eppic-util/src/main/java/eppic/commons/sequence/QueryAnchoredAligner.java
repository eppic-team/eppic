package eppic.commons.sequence;

import org.biojava.nbio.alignment.Alignments;
import org.biojava.nbio.alignment.Alignments.PairwiseSequenceAlignerType;
import org.biojava.nbio.alignment.SimpleGapPenalty;
import org.biojava.nbio.core.alignment.matrices.SubstitutionMatrixHelper;
import org.biojava.nbio.core.alignment.template.AlignedSequence;
import org.biojava.nbio.core.alignment.template.SequencePair;
import org.biojava.nbio.core.alignment.template.SubstitutionMatrix;
import org.biojava.nbio.core.exceptions.CompoundNotFoundException;
import org.biojava.nbio.core.sequence.ProteinSequence;
import org.biojava.nbio.core.sequence.compound.AminoAcidCompound;
import org.biojava.nbio.core.sequence.compound.AminoAcidCompoundSet;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds a query-anchored multiple sequence alignment out of pairwise alignments
 * of each homolog to the query, as an alternative to a progressive MSA (e.g. clustalo).
 * <p>
 * Each homolog is aligned to the query with Smith-Waterman (BLOSUM62). The resulting
 * alignment has one column per query position, plus extra columns where some homolog has
 * residues inserted relative to the query. Insertions of different homologs at the same
 * query position share columns and are not aligned to each other, which is fine for
 * per-query-position profiles (e.g. column entropies at query positions), the purpose of this class.
 * Homolog residues outside the local alignment go in the columns before the first query position
 * (N-terminal overhang) or after the last (C-terminal overhang).
 * <p>
 * The rows keep every residue of the input sequences: removing the gaps from a row gives back
 * its input sequence, and the query row has no gaps at query positions.
 */
public class QueryAnchoredAligner {

	public static final int GAP_OPEN = 10;
	public static final int GAP_EXTEND = 1;

	private static final SubstitutionMatrix<AminoAcidCompound> MATRIX = SubstitutionMatrixHelper.getBlosum62();

	private static final char GAP = MultipleSequenceAlignment.GAPCHARACTER;

	/**
	 * The alignment of one homolog projected onto the query.
	 */
	static class QueryProjection {
		/** residue of the homolog aligned to each query position (0-based), or gap */
		final char[] aligned;
		/** residues of the homolog inserted after each query position: index i+1 holds those after query position i,
		 * index 0 those before the first query position, index queryLength those after the last */
		final String[] insertions;

		QueryProjection(int queryLength) {
			aligned = new char[queryLength];
			java.util.Arrays.fill(aligned, GAP);
			insertions = new String[queryLength + 1];
			java.util.Arrays.fill(insertions, "");
		}
	}

	private QueryAnchoredAligner() {}

	/**
	 * Aligns each of the given sequences to the query and assembles the query-anchored alignment.
	 * @param queryTag the tag of the query in the returned alignment
	 * @param query the query sequence (no gaps)
	 * @param tags the tags of the other sequences, must be distinct and different from the queryTag
	 * @param seqs the other sequences (no gaps), in the same order as tags
	 * @return the alignment, with the query first and then the other sequences in the given order
	 * @throws AlignmentConstructionException if tags are repeated or a sequence is empty
	 */
	public static MultipleSequenceAlignment align(String queryTag, String query, List<String> tags, List<String> seqs)
			throws AlignmentConstructionException {

		if (tags.size() != seqs.size()) {
			throw new AlignmentConstructionException("Different number of tags (" + tags.size() + ") and sequences (" + seqs.size() + ") given");
		}
		if (query.isEmpty()) {
			throw new AlignmentConstructionException("Empty query sequence " + queryTag);
		}

		ProteinSequence querySeq = toProteinSequence(queryTag, query);

		List<QueryProjection> projections = new ArrayList<>(seqs.size());
		for (int i = 0; i < seqs.size(); i++) {
			if (seqs.get(i).isEmpty()) {
				throw new AlignmentConstructionException("Empty sequence " + tags.get(i));
			}
			projections.add(project(querySeq, query.length(), toProteinSequence(tags.get(i), seqs.get(i)), seqs.get(i)));
		}

		// the width of each insertion slot is the longest insertion any homolog has there
		int[] slotWidths = new int[query.length() + 1];
		for (QueryProjection p : projections) {
			for (int s = 0; s < slotWidths.length; s++) {
				slotWidths[s] = Math.max(slotWidths[s], p.insertions[s].length());
			}
		}

		String[] allTags = new String[seqs.size() + 1];
		String[] rows = new String[seqs.size() + 1];
		allTags[0] = queryTag;
		rows[0] = buildRow(query.toCharArray(), null, slotWidths);
		for (int i = 0; i < projections.size(); i++) {
			allTags[i + 1] = tags.get(i);
			rows[i + 1] = buildRow(projections.get(i).aligned, projections.get(i).insertions, slotWidths);
		}

		return new MultipleSequenceAlignment(allTags, rows);
	}

	/**
	 * Aligns the homolog to the query (Smith-Waterman) and projects the alignment onto the query positions.
	 */
	static QueryProjection project(ProteinSequence querySeq, int queryLength, ProteinSequence homSeq, String hom) {

		QueryProjection proj = new QueryProjection(queryLength);

		SequencePair<ProteinSequence, AminoAcidCompound> pair = Alignments.getPairwiseAlignment(
				querySeq, homSeq, PairwiseSequenceAlignerType.LOCAL, new SimpleGapPenalty(GAP_OPEN, GAP_EXTEND), MATRIX);

		AlignedSequence<ProteinSequence, AminoAcidCompound> qa = pair.getQuery();
		AlignedSequence<ProteinSequence, AminoAcidCompound> ta = pair.getTarget();

		// the 1-based homolog positions covered by the local alignment
		int firstHom = -1;
		int lastHom = -1;
		// number of query positions passed so far, which is also the insertion slot for a residue found now
		int querySlot = -1;
		StringBuilder insertion = new StringBuilder();

		for (int col = 1; col <= pair.getLength(); col++) {
			boolean qGap = qa.isGap(col);
			boolean tGap = ta.isGap(col);
			int qi = qGap ? -1 : qa.getSequenceIndexAt(col);
			int ti = tGap ? -1 : ta.getSequenceIndexAt(col);

			if (!tGap) {
				if (firstHom == -1) firstHom = ti;
				lastHom = ti;
			}

			if (!qGap) {
				if (insertion.length() > 0) {
					proj.insertions[querySlot] = insertion.toString();
					insertion.setLength(0);
				}
				querySlot = qi;
				if (!tGap) {
					proj.aligned[qi - 1] = hom.charAt(ti - 1);
				}
			} else if (!tGap) {
				// a local alignment can't start with a gap, so the query has been seen already here
				insertion.append(hom.charAt(ti - 1));
			}
		}
		if (insertion.length() > 0) {
			// can't really happen in a local alignment (it can't end with a gap), but just in case
			proj.insertions[querySlot] = insertion.toString();
		}

		if (firstHom == -1) {
			// no alignment at all (e.g. no positive score): all the homolog is overhang
			proj.insertions[queryLength] = hom;
			return proj;
		}

		// the homolog residues outside the local alignment go at the ends of the alignment
		proj.insertions[0] = hom.substring(0, firstHom - 1) + proj.insertions[0];
		proj.insertions[queryLength] = proj.insertions[queryLength] + hom.substring(lastHom);

		return proj;
	}

	/**
	 * Lays out a row: insertion slot 0 (right-justified, so N-terminal overhangs end next to the first query position),
	 * then each query position followed by its insertion slot (left-justified)
	 */
	private static String buildRow(char[] aligned, String[] insertions, int[] slotWidths) {
		StringBuilder sb = new StringBuilder();
		String first = insertions == null ? "" : insertions[0];
		pad(sb, slotWidths[0] - first.length());
		sb.append(first);
		for (int i = 0; i < aligned.length; i++) {
			sb.append(aligned[i]);
			String ins = insertions == null ? "" : insertions[i + 1];
			sb.append(ins);
			pad(sb, slotWidths[i + 1] - ins.length());
		}
		return sb.toString();
	}

	private static void pad(StringBuilder sb, int n) {
		for (int i = 0; i < n; i++) sb.append(GAP);
	}

	/**
	 * Letters not known to BioJava's amino acid set are aligned as X. The original letters are used in the output.
	 */
	private static ProteinSequence toProteinSequence(String tag, String seq) throws AlignmentConstructionException {
		AminoAcidCompoundSet compoundSet = AminoAcidCompoundSet.getAminoAcidCompoundSet();
		StringBuilder sb = new StringBuilder(seq.length());
		for (int i = 0; i < seq.length(); i++) {
			String c = String.valueOf(Character.toUpperCase(seq.charAt(i)));
			if (seq.charAt(i) == GAP) {
				throw new AlignmentConstructionException("Sequence " + tag + " contains gaps");
			}
			sb.append(compoundSet.getCompoundForString(c) == null ? "X" : c);
		}
		try {
			return new ProteinSequence(sb.toString());
		} catch (CompoundNotFoundException e) {
			throw new AlignmentConstructionException("Can't read sequence " + tag + ": " + e.getMessage());
		}
	}
}
