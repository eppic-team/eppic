package eppic.assembly.enumeration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jgrapht.Graph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Point group symmetry of a finite assembly, from its graph alone: no coordinates.
 * <p>
 * The enumeration assumes that the members of an interface cluster are equivalent, and its
 * equivalence filter guarantees that every copy of an entity has the same (cluster, side)
 * contacts. The symmetry of the assembly under that assumption is the group of automorphisms of
 * its labelled graph: permutations of the chains that keep entities, and map every edge to an
 * edge of the same cluster with the chains on the same sides (sides as in the equivalence filter:
 * isologous between copies of one entity, otherwise first or second partner).
 * <p>
 * When the (cluster, side) contacts of every chain are all different, which is the usual case
 * (a chain uses a surface patch for one partner), an automorphism is fixed by the image of a
 * single chain: it is found by walking the graph, and the group acts freely on the chains, as a
 * rotation group does. Its abstract type gives the point group: cyclic Cn, dihedral Dn, or T, O,
 * I. This is independent of the coordinates: pseudo-symmetric copies (e.g. NCS dimers related by
 * a 100° rotation, 3l76) are labelled as their graph says.
 * <p>
 * Otherwise (a chain with two contacts of the same cluster and side, e.g. a ring whose interface
 * is flagged isologous) the labels come from the rules of the previous EPPIC enumeration, on the
 * number of copies n of the least frequent entity: C1 for n = 1, Cn for n = 2 or n odd or a ring
 * of n, T, O and I for 12, 24 and multiples of 60 with rings of 3, 4 or 5, D(n/2) otherwise.
 */
public final class GraphPointGroup {

	private static final Logger logger = LoggerFactory.getLogger(GraphPointGroup.class);

	private GraphPointGroup() {
	}

	/**
	 * @return the point group symmetry of the given connected assembly graph: "Cn", "Dn", "T",
	 * "O" or "I"
	 */
	public static <V extends ChainVertex, E extends InterfaceEdge> String of(Graph<V, E> g) {
		List<V> vs = new ArrayList<>(g.vertexSet());
		int n = vs.size();
		if (n <= 1) return "C1";

		Map<V, Integer> idx = new HashMap<>();
		int[] entity = new int[n];
		for (int i = 0; i < n; i++) {
			idx.put(vs.get(i), i);
			entity[i] = vs.get(i).getEntityId();
		}
		// per vertex: (cluster, side) code -> neighbour; null if a code is repeated
		List<Map<Integer, Integer>> contacts = new ArrayList<>();
		for (int i = 0; i < n; i++) contacts.add(new HashMap<>());
		boolean rigid = true;
		for (E e : g.edgeSet()) {
			int s = idx.get(g.getEdgeSource(e));
			int t = idx.get(g.getEdgeTarget(e));
			boolean iso = e.isIsologous() && entity[s] == entity[t];
			int c = e.getClusterId();
			if (contacts.get(s).put(3 * c + (iso ? 0 : 1), t) != null) rigid = false;
			if (contacts.get(t).put(3 * c + (iso ? 0 : 2), s) != null) rigid = false;
		}

		if (rigid) {
			String pg = fromAutomorphisms(n, entity, contacts);
			if (pg != null) return pg;
			logger.info("Automorphisms of the assembly graph with chains {} are not a point group. Using the rules on cycles", vs);
		} else {
			logger.debug("Assembly graph with chains {} has chains with repeated contacts. Using the rules on cycles", vs);
		}
		return fromRules(g, vs, idx, entity);
	}

	/**
	 * @return the point group of the automorphism group, or null if it is not a finite rotation group
	 */
	private static String fromAutomorphisms(int n, int[] entity, List<Map<Integer, Integer>> contacts) {
		// anchor: a chain of the least frequent entity
		Map<Integer, Integer> counts = new HashMap<>();
		for (int e : entity) counts.merge(e, 1, Integer::sum);
		int anchor = 0;
		for (int i = 1; i < n; i++) {
			if (counts.get(entity[i]) < counts.get(entity[anchor])) anchor = i;
		}

		// every automorphism is fixed by the image of the anchor: index elements by it
		Map<Integer, int[]> group = new HashMap<>();
		for (int u = 0; u < n; u++) {
			if (entity[u] != entity[anchor]) continue;
			int[] p = extend(n, entity, contacts, anchor, u);
			if (p != null) group.put(u, p);
		}
		int order = group.size();
		if (order == 1) return "C1";

		// free action: the order of an element is the length of the anchor's cycle
		Map<Integer, Integer> elementOrders = new HashMap<>();
		int maxOrder = 1;
		for (Map.Entry<Integer, int[]> en : group.entrySet()) {
			int k = 1;
			for (int x = en.getValue()[anchor]; x != anchor; x = en.getValue()[x]) k++;
			elementOrders.put(en.getKey(), k);
			maxOrder = Math.max(maxOrder, k);
		}

		if (maxOrder == order) return "C" + order;
		if (order == 12 && maxOrder == 3) return "T";
		if (order == 24 && maxOrder == 4) return "O";
		if (order == 60 && maxOrder == 5) return "I";
		if (order % 2 == 0 && maxOrder == order / 2 && isDihedral(group, elementOrders, anchor, order / 2)) {
			return "D" + order / 2;
		}
		return null;
	}

	/**
	 * Extends anchor -> u to an automorphism by walking the graph: with distinct contacts per chain
	 * every neighbour's image is forced.
	 * @return the permutation, or null if there is no automorphism mapping anchor to u
	 */
	private static int[] extend(int n, int[] entity, List<Map<Integer, Integer>> contacts, int anchor, int u) {
		int[] img = new int[n];
		Arrays.fill(img, -1);
		boolean[] used = new boolean[n];
		img[anchor] = u;
		used[u] = true;
		Deque<Integer> queue = new ArrayDeque<>();
		queue.add(anchor);
		while (!queue.isEmpty()) {
			int x = queue.poll();
			int y = img[x];
			Map<Integer, Integer> cx = contacts.get(x);
			Map<Integer, Integer> cy = contacts.get(y);
			if (cx.size() != cy.size()) return null;
			for (Map.Entry<Integer, Integer> en : cx.entrySet()) {
				Integer y2 = cy.get(en.getKey());
				if (y2 == null) return null;
				int x2 = en.getValue();
				if (img[x2] < 0) {
					if (used[y2] || entity[x2] != entity[y2]) return null;
					img[x2] = y2;
					used[y2] = true;
					queue.add(x2);
				} else if (img[x2] != y2) {
					return null;
				}
			}
		}
		// the graph is connected: every chain is mapped
		return img;
	}

	/**
	 * @return true if the group has an element r of order m and an involution s outside of the
	 * subgroup generated by r with s r s = r<sup>-1</sup>
	 */
	private static boolean isDihedral(Map<Integer, int[]> group, Map<Integer, Integer> elementOrders, int anchor, int m) {
		for (Map.Entry<Integer, int[]> re : group.entrySet()) {
			if (elementOrders.get(re.getKey()) != m) continue;
			int[] r = re.getValue();
			// the subgroup generated by r, by image of the anchor
			Set<Integer> cyclic = new HashSet<>();
			for (int x = anchor, k = 0; k < m; k++, x = r[x]) cyclic.add(x);
			int rInvAnchor = -1;
			for (int x : cyclic) if (r[x] == anchor) rInvAnchor = x;
			for (Map.Entry<Integer, int[]> se : group.entrySet()) {
				if (cyclic.contains(se.getKey()) || elementOrders.get(se.getKey()) != 2) continue;
				int[] s = se.getValue();
				// s r s applied to the anchor
				if (s[r[s[anchor]]] == rInvAnchor) return true;
			}
		}
		return false;
	}

	/**
	 * The rules of the previous enumeration (SubAssembly.getSymmetry()), on the least frequent
	 * entity, with cycles of one cluster approximated by its connected pieces.
	 */
	private static <V extends ChainVertex, E extends InterfaceEdge> String fromRules(Graph<V, E> g, List<V> vs,
			Map<V, Integer> idx, int[] entity) {
		Map<Integer, Integer> counts = new HashMap<>();
		for (int e : entity) counts.merge(e, 1, Integer::sum);
		int n = Integer.MAX_VALUE;
		for (int c : counts.values()) n = Math.min(n, c);

		if (n == 1) return "C1";
		if (n % 2 != 0 || n == 2) return "C" + n;

		boolean homomer = counts.size() == 1;
		Set<Integer> clusters = new HashSet<>();
		for (E e : g.edgeSet()) clusters.add(e.getClusterId());
		if (homomer && clusters.size() == 1) return "C" + n;

		// sizes of the rings formed by each cluster alone, between copies of one entity
		Set<Integer> ringSizes = new HashSet<>();
		for (int c : clusters) {
			int[] parent = new int[vs.size()];
			for (int i = 0; i < parent.length; i++) parent[i] = i;
			int[] degree = new int[vs.size()];
			for (E e : g.edgeSet()) {
				if (e.getClusterId() != c) continue;
				int s = idx.get(g.getEdgeSource(e));
				int t = idx.get(g.getEdgeTarget(e));
				if (entity[s] != entity[t]) continue;
				degree[s]++;
				degree[t]++;
				parent[find(parent, s)] = find(parent, t);
			}
			Map<Integer, Integer> sizes = new HashMap<>();
			Map<Integer, Boolean> ring = new HashMap<>();
			for (int i = 0; i < parent.length; i++) {
				int r = find(parent, i);
				sizes.merge(r, 1, Integer::sum);
				ring.merge(r, degree[i] == 2, Boolean::logicalAnd);
			}
			for (Map.Entry<Integer, Integer> en : sizes.entrySet()) {
				if (en.getValue() > 2 && ring.get(en.getKey())) ringSizes.add(en.getValue());
			}
		}
		if (ringSizes.contains(n)) return "C" + n;
		if (n == 12 && ringSizes.contains(3)) return "T";
		if (n == 24 && ringSizes.contains(4)) return "O";
		if (n % 60 == 0) return "I";
		return "D" + n / 2;
	}

	private static int find(int[] parent, int i) {
		while (parent[i] != i) {
			parent[i] = parent[parent[i]];
			i = parent[i];
		}
		return i;
	}
}
