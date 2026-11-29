package eppic.commons.sequence;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class TestQueryAnchoredAligner {

	// human ubiquitin
	private static final String QUERY = "MQIFVKTLTGKTITLEVEPSDTIENVKAKIQDKEGIPPDQQRLIFAGKQLEDGRTLSDYNIQKESTLHLVLRLRGG";

	@Test
	public void testIdentical() throws AlignmentConstructionException {
		MultipleSequenceAlignment aln = QueryAnchoredAligner.align("q", QUERY, List.of("h1"), List.of(QUERY));
		assertEquals(2, aln.getNumberOfSequences());
		assertEquals(QUERY, aln.getAlignedSequence("q"));
		assertEquals(QUERY, aln.getAlignedSequence("h1"));
	}

	@Test
	public void testNoHomologs() throws AlignmentConstructionException {
		MultipleSequenceAlignment aln = QueryAnchoredAligner.align("q", QUERY, Collections.emptyList(), Collections.emptyList());
		assertEquals(1, aln.getNumberOfSequences());
		assertEquals(QUERY, aln.getAlignedSequence("q"));
	}

	@Test
	public void testDeletionInHomolog() throws AlignmentConstructionException {
		// delete the 4 residues at query positions 31-34 (QDKE)
		String hom = QUERY.substring(0, 30) + QUERY.substring(34);
		MultipleSequenceAlignment aln = QueryAnchoredAligner.align("q", QUERY, List.of("h1"), List.of(hom));
		// no insertion columns needed: the alignment is as long as the query
		assertEquals(QUERY, aln.getAlignedSequence("q"));
		assertEquals(QUERY.length(), aln.getAlignmentLength());
		assertEquals(hom, aln.getSequenceNoGaps("h1"));
		String row = aln.getAlignedSequence("h1");
		assertEquals(4, row.chars().filter(c -> c == '-').count());
		// the residues around the deletion stay aligned to the query
		assertEquals(QUERY.substring(0, 25), row.substring(0, 25));
		assertEquals(QUERY.substring(40), row.substring(40));
	}

	@Test
	public void testInsertionsAndOverhangs() throws AlignmentConstructionException {
		// h1: insertion of 5 residues after query position 38, unrelated N-terminal extension of 6 residues
		String h1 = "WWWWWW" + QUERY.substring(0, 38) + "HHHHH" + QUERY.substring(38);
		// h2: insertion of 2 residues after query position 38, unrelated C-terminal extension of 3 residues
		String h2 = QUERY.substring(0, 38) + "YY" + QUERY.substring(38) + "WCW";
		// h3: N-terminal fragment only
		String h3 = QUERY.substring(0, 50);

		MultipleSequenceAlignment aln = QueryAnchoredAligner.align("q", QUERY, List.of("h1", "h2", "h3"), List.of(h1, h2, h3));

		// all residues of every sequence are kept
		assertEquals(QUERY, aln.getSequenceNoGaps("q"));
		assertEquals(h1, aln.getSequenceNoGaps("h1"));
		assertEquals(h2, aln.getSequenceNoGaps("h2"));
		assertEquals(h3, aln.getSequenceNoGaps("h3"));

		// query + 6 N-terminal overhang + 5 insertion columns + 3 C-terminal overhang
		assertEquals(QUERY.length() + 6 + 5 + 3, aln.getAlignmentLength());

		// every query position has the matching residue of every homolog that covers it
		for (int i = 1; i <= QUERY.length(); i++) {
			int col = aln.seq2al("q", i);
			String column = aln.getColumn(col);
			char q = QUERY.charAt(i - 1);
			assertEquals(q, column.charAt(aln.getIndexFromTag("h1")));
			assertEquals(q, column.charAt(aln.getIndexFromTag("h2")));
			assertEquals(i <= 50 ? q : '-', column.charAt(aln.getIndexFromTag("h3")));
		}

		// the insertion columns are gaps in the query and hold the inserted residues, left-justified
		String q = aln.getAlignedSequence("q");
		int insStart = aln.seq2al("q", 38); // 1-based column of query position 38, insertions follow
		assertEquals("-----", q.substring(insStart, insStart + 5));
		assertEquals("HHHHH", aln.getAlignedSequence("h1").substring(insStart, insStart + 5));
		assertEquals("YY---", aln.getAlignedSequence("h2").substring(insStart, insStart + 5));

		// overhangs go at the ends of the alignment
		assertTrue(aln.getAlignedSequence("h1").startsWith("WWWWWW"));
		assertTrue(aln.getAlignedSequence("h2").endsWith("WCW"));
		assertTrue(q.startsWith("------"));
		assertTrue(q.endsWith("---"));
	}

	@Test
	public void testColumnEntropiesAtQueryPositions() throws AlignmentConstructionException {
		// 2 homologs identical to the query, 1 with a mutation (K6R, same MIRNY_6 group) and 1 with a deletion at position 6
		String mut = QUERY.substring(0, 5) + "R" + QUERY.substring(6);
		String del = QUERY.substring(0, 5) + QUERY.substring(6);
		MultipleSequenceAlignment aln = QueryAnchoredAligner.align("q", QUERY,
				Arrays.asList("h1", "h2", "h3", "h4"), Arrays.asList(QUERY, QUERY, mut, del));
		AAAlphabet alphabet = new AAAlphabet(AAAlphabet.MIRNY_6);
		// a fully conserved position
		assertEquals(0.0, aln.getColumnEntropy(aln.seq2al("q", 20), alphabet), 1e-9);
		// position 6: 4 of 5 in the KR group, 1 gap (gaps count in the denominator only)
		double p = 4.0 / 5.0;
		assertEquals(-p * Math.log(p) / Math.log(2), aln.getColumnEntropy(aln.seq2al("q", 6), alphabet), 1e-9);
	}

	@Test
	public void testNonStandardLetters() throws AlignmentConstructionException {
		String hom = QUERY.substring(0, 10) + "B" + QUERY.substring(11, 40) + "Z" + QUERY.substring(41);
		MultipleSequenceAlignment aln = QueryAnchoredAligner.align("q", QUERY, List.of("h1"), List.of(hom));
		assertEquals(hom, aln.getAlignedSequence("h1"));
	}

	@Test(expected = AlignmentConstructionException.class)
	public void testGappedInput() throws AlignmentConstructionException {
		QueryAnchoredAligner.align("q", QUERY, List.of("h1"), List.of("MQIF-VKTL"));
	}
}
