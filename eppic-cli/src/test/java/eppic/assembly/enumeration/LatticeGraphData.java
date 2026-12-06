package eppic.assembly.enumeration;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import eppic.assembly.enumeration.TestLattice.Edge;
import eppic.assembly.enumeration.TestLattice.Vertex;

/**
 * Reads the unit-cell graphs written by {@link LatticeGraphDataGenerator}
 * (see the header of the resource file for the format).
 */
class LatticeGraphData {

	static final String RESOURCE = "/eppic/assembly/enumeration/lattice-graphs.txt";

	record Cluster(int id, double avgArea, boolean isologous, boolean infinite) {
	}

	record ProdAssembly(int id, Set<Integer> clusterIds, boolean topologicallyValid, List<String> contents) {
	}

	static class Entry {
		final String pdbId;
		String title;
		String spaceGroup;
		boolean prodExhaustive;
		int numOperators;
		final TestLattice lattice = new TestLattice();
		/** entity id to representative chain */
		final Map<Integer, String> entityRepChain = new LinkedHashMap<>();
		final Map<Integer, Cluster> clusters = new LinkedHashMap<>();
		final List<ProdAssembly> prodAssemblies = new ArrayList<>();

		Entry(String pdbId) {
			this.pdbId = pdbId;
		}

		@Override
		public String toString() {
			return pdbId + " (" + spaceGroup + ", " + lattice.graph.vertexSet().size() + " vertices, " + clusters.size()
					+ " clusters)";
		}
	}

	static Map<String, Entry> load() throws IOException {
		try (InputStream is = LatticeGraphData.class.getResourceAsStream(RESOURCE)) {
			if (is == null) throw new IOException("Resource not found: " + RESOURCE);
			return load(new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8)));
		}
	}

	static Map<String, Entry> load(BufferedReader r) throws IOException {
		Map<String, Entry> entries = new LinkedHashMap<>();
		Entry cur = null;
		Map<String, Vertex> vertices = new HashMap<>();
		String line;
		int lineNo = 0;
		while ((line = r.readLine()) != null) {
			lineNo++;
			if (line.isBlank() || line.startsWith("#")) continue;
			String[] f = line.split("\t", -1);
			try {
				switch (f[0]) {
				case "ENTRY" -> {
					cur = new Entry(f[1]);
					vertices.clear();
					entries.put(cur.pdbId, cur);
				}
				case "TITLE" -> cur.title = f[1];
				case "SPACEGROUP" -> cur.spaceGroup = f[1];
				case "EXHAUSTIVE" -> cur.prodExhaustive = Boolean.parseBoolean(f[1]);
				case "CELL" -> {
				}
				case "OPERATOR" -> cur.numOperators++;
				case "ENTITY" -> cur.entityRepChain.put(Integer.parseInt(f[1]), f[2]);
				case "VERTEX" -> {
					Vertex v = cur.lattice.v(f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]));
					vertices.put(f[1] + "_" + f[2], v);
				}
				case "CLUSTER" -> {
					int id = Integer.parseInt(f[1]);
					cur.clusters.put(id, new Cluster(id, Double.parseDouble(f[2]), Boolean.parseBoolean(f[3]),
							Boolean.parseBoolean(f[4])));
				}
				case "INTERFACE" -> {
				}
				case "EDGE" -> {
					Vertex s = vertices.get(f[3] + "_" + f[4]);
					Vertex t = vertices.get(f[5] + "_" + f[6]);
					if (s == null || t == null) throw new IOException("Unknown vertex");
					cur.lattice.add(Integer.parseInt(f[1]), s, t, Integer.parseInt(f[2]), Integer.parseInt(f[7]), Integer.parseInt(f[8]),
							Integer.parseInt(f[9]), Boolean.parseBoolean(f[10]));
				}
				case "PRODASSEMBLY" -> cur.prodAssemblies.add(new ProdAssembly(Integer.parseInt(f[1]), parseIds(f[2]),
						Boolean.parseBoolean(f[3]), Arrays.asList(f[4].split(" \\+ "))));
				case "END" -> cur = null;
				default -> throw new IOException("Unknown record " + f[0]);
				}
			} catch (RuntimeException e) {
				throw new IOException("Error at line " + lineNo + ": " + line, e);
			}
		}
		return entries;
	}

	private static Set<Integer> parseIds(String s) {
		Set<Integer> ids = new TreeSet<>();
		s = s.replace("{", "").replace("}", "").trim();
		if (s.isEmpty()) return ids;
		for (String p : s.split(",")) ids.add(Integer.parseInt(p.trim()));
		return ids;
	}
}
