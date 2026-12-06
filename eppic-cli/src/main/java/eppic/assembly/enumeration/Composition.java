package eppic.assembly.enumeration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The composition of an assembly: number of chains of each entity.
 */
public final class Composition {

	private final SortedMap<Integer, Integer> entityCounts;

	public Composition(Map<Integer, Integer> entityCounts) {
		this.entityCounts = Collections.unmodifiableSortedMap(new TreeMap<>(entityCounts));
	}

	/**
	 * @return entity id to number of chains of that entity
	 */
	public SortedMap<Integer, Integer> getEntityCounts() {
		return entityCounts;
	}

	public int getNumChains() {
		return entityCounts.values().stream().mapToInt(Integer::intValue).sum();
	}

	/**
	 * @return a stoichiometry formula such as A2B2: entities are lettered by
	 * decreasing count, then increasing entity id; counts of 1 are omitted
	 */
	public String getFormula() {
		List<Map.Entry<Integer, Integer>> entries = new ArrayList<>(entityCounts.entrySet());
		entries.sort((a, b) -> a.getValue().equals(b.getValue())
				? Integer.compare(a.getKey(), b.getKey())
				: Integer.compare(b.getValue(), a.getValue()));
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < entries.size(); i++) {
			sb.append(letter(i));
			int c = entries.get(i).getValue();
			if (c > 1) sb.append(c);
		}
		return sb.toString();
	}

	private static String letter(int i) {
		// A..Z, then AA, AB, ...
		StringBuilder sb = new StringBuilder();
		i++;
		while (i > 0) {
			i--;
			sb.insert(0, (char) ('A' + i % 26));
			i /= 26;
		}
		return sb.toString();
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof Composition c && c.entityCounts.equals(entityCounts);
	}

	@Override
	public int hashCode() {
		return entityCounts.hashCode();
	}

	/**
	 * @return e.g. "A2B2 {1=2, 2=2}", with entity ids to counts in braces
	 */
	@Override
	public String toString() {
		return getFormula() + " " + entityCounts;
	}
}
