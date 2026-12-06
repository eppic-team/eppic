package eppic.assembly.enumeration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.jgrapht.Graph;

/**
 * Canonical form of a small labelled graph: two assembly graphs get the same string
 * if and only if they are isomorphic, respecting vertex labels (entity), edge labels
 * (cluster id) and, for heterologous interfaces, edge direction (which side of the
 * interface each chain is on). Multiple edges between two vertices are supported.
 * <p>
 * Uses individualization-refinement (the idea behind nauty/bliss): colour refinement
 * to an equitable partition, then individualize each vertex of the first non-singleton
 * cell in turn and recurse; the canonical form is the lexicographically smallest
 * certificate over all leaves. There is no automorphism pruning, so the number of
 * leaves is about the order of the automorphism group. That is fine for assemblies
 * (a few dozen chains, point-group symmetry), not for arbitrary large graphs.
 */
public final class CanonicalForm {

	private final int n;
	private final int[] labels;
	/** for each vertex, sorted neighbour indices */
	private final int[][] nbrs;
	/** for each vertex and neighbour position, the sorted edge codes as a string */
	private final String[][] codes;
	private String best;

	private CanonicalForm(int n, int[] labels, int[][] nbrs, String[][] codes) {
		this.n = n;
		this.labels = labels;
		this.nbrs = nbrs;
		this.codes = codes;
	}

	/**
	 * @return the canonical form of the given graph
	 */
	public static <V extends ChainVertex, E extends InterfaceEdge> String of(Graph<V, E> g) {
		List<V> vs = new ArrayList<>(g.vertexSet());
		int n = vs.size();
		Map<V, Integer> idx = new HashMap<>();
		int[] labels = new int[n];
		for (int i = 0; i < n; i++) {
			idx.put(vs.get(i), i);
			labels[i] = vs.get(i).getEntityId();
		}
		List<TreeMap<Integer, List<String>>> adj = new ArrayList<>();
		for (int i = 0; i < n; i++) adj.add(new TreeMap<>());
		for (E e : g.edgeSet()) {
			int s = idx.get(g.getEdgeSource(e));
			int t = idx.get(g.getEdgeTarget(e));
			int c = e.getClusterId();
			if (e.isIsologous()) {
				addCode(adj, s, t, c + "=");
				if (s != t) addCode(adj, t, s, c + "=");
			} else {
				addCode(adj, s, t, c + ">");
				addCode(adj, t, s, c + "<");
			}
		}
		int[][] nbrs = new int[n][];
		String[][] codes = new String[n][];
		for (int i = 0; i < n; i++) {
			TreeMap<Integer, List<String>> m = adj.get(i);
			nbrs[i] = new int[m.size()];
			codes[i] = new String[m.size()];
			int p = 0;
			for (Map.Entry<Integer, List<String>> en : m.entrySet()) {
				List<String> l = en.getValue();
				Collections.sort(l);
				nbrs[i][p] = en.getKey();
				codes[i][p] = String.join(",", l);
				p++;
			}
		}
		CanonicalForm cf = new CanonicalForm(n, labels, nbrs, codes);
		if (n == 0) return "0;";
		// initial colours from vertex labels
		TreeSet<Integer> distinct = new TreeSet<>();
		for (int l : labels) distinct.add(l);
		List<Integer> sorted = new ArrayList<>(distinct);
		int[] colors = new int[n];
		for (int i = 0; i < n; i++) colors[i] = Collections.binarySearch(sorted, labels[i]);
		cf.search(colors);
		return cf.best;
	}

	private static void addCode(List<TreeMap<Integer, List<String>>> adj, int a, int b, String code) {
		adj.get(a).computeIfAbsent(b, k -> new ArrayList<>()).add(code);
	}

	private void search(int[] colors) {
		colors = refine(colors);
		int[] counts = new int[n];
		for (int c : colors) counts[c]++;
		int target = -1;
		for (int c = 0; c < n; c++) {
			if (counts[c] > 1) {
				target = c;
				break;
			}
		}
		if (target < 0) {
			String cert = certificate(colors);
			if (best == null || cert.compareTo(best) < 0) best = cert;
			return;
		}
		for (int v = 0; v < n; v++) {
			if (colors[v] != target) continue;
			int[] c2 = new int[n];
			for (int u = 0; u < n; u++) c2[u] = colors[u] * 2 + (u == v ? 0 : 1);
			search(c2);
		}
	}

	/**
	 * Colour refinement until stable. Colour ids are assigned from sorted signatures,
	 * so they don't depend on the vertex order. Returns colours in [0, numColours).
	 */
	private int[] refine(int[] colors) {
		int k = -1;
		while (true) {
			String[] sig = new String[n];
			for (int i = 0; i < n; i++) {
				List<String> parts = new ArrayList<>(nbrs[i].length);
				for (int p = 0; p < nbrs[i].length; p++) {
					parts.add(colors[nbrs[i][p]] + ":" + codes[i][p]);
				}
				Collections.sort(parts);
				sig[i] = colors[i] + "|" + String.join(";", parts);
			}
			TreeMap<String, Integer> ranks = new TreeMap<>();
			for (String s : sig) ranks.put(s, 0);
			int r = 0;
			for (Map.Entry<String, Integer> en : ranks.entrySet()) en.setValue(r++);
			int[] next = new int[n];
			for (int i = 0; i < n; i++) next[i] = ranks.get(sig[i]);
			colors = next;
			if (ranks.size() == k) return colors;
			k = ranks.size();
		}
	}

	/**
	 * Certificate of a discrete colouring: the graph relabelled by colour.
	 */
	private String certificate(int[] colors) {
		int[] inv = new int[n];
		for (int i = 0; i < n; i++) inv[colors[i]] = i;
		StringBuilder sb = new StringBuilder();
		sb.append(n).append(';');
		for (int a = 0; a < n; a++) {
			if (a > 0) sb.append(',');
			sb.append(labels[inv[a]]);
		}
		sb.append(';');
		for (int a = 0; a < n; a++) {
			int i = inv[a];
			TreeMap<Integer, String> row = new TreeMap<>();
			for (int p = 0; p < nbrs[i].length; p++) {
				int b = colors[nbrs[i][p]];
				if (b >= a) row.put(b, codes[i][p]);
			}
			for (Map.Entry<Integer, String> en : row.entrySet()) {
				sb.append(a).append('-').append(en.getKey()).append(':').append(en.getValue()).append(' ');
			}
		}
		return sb.toString();
	}
}
