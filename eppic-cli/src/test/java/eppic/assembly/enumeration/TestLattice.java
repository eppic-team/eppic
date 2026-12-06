package eppic.assembly.enumeration;

import org.jgrapht.graph.Pseudograph;

/**
 * Helpers to build unit-cell graphs by hand for tests.
 */
class TestLattice {

	record Vertex(String chainId, int operatorId, int entityId) implements ChainVertex {
		@Override
		public String getChainId() {
			return chainId;
		}

		@Override
		public int getOperatorId() {
			return operatorId;
		}

		@Override
		public int getEntityId() {
			return entityId;
		}

		@Override
		public String toString() {
			return chainId + "_" + operatorId;
		}
	}

	/** identity equality, so that the graph can hold parallel edges */
	static final class Edge implements InterfaceEdge {
		final int interfaceId;
		final int clusterId;
		final CellTranslation t;
		final boolean isologous;

		Edge(int interfaceId, int clusterId, CellTranslation t, boolean isologous) {
			this.interfaceId = interfaceId;
			this.clusterId = clusterId;
			this.t = t;
			this.isologous = isologous;
		}

		@Override
		public int getInterfaceId() {
			return interfaceId;
		}

		@Override
		public int getClusterId() {
			return clusterId;
		}

		@Override
		public CellTranslation getTranslation() {
			return t;
		}

		@Override
		public boolean isIsologous() {
			return isologous;
		}

		@Override
		public String toString() {
			return "c" + clusterId + t;
		}
	}

	final Pseudograph<Vertex, Edge> graph = new Pseudograph<>(Edge.class);
	private int nextInterfaceId = 1;

	Vertex v(String chain, int op, int entity) {
		Vertex v = new Vertex(chain, op, entity);
		graph.addVertex(v);
		return v;
	}

	Edge iso(Vertex u, Vertex w, int cluster, int x, int y, int z) {
		return add(u, w, cluster, x, y, z, true);
	}

	Edge hetero(Vertex u, Vertex w, int cluster, int x, int y, int z) {
		return add(u, w, cluster, x, y, z, false);
	}

	Edge add(Vertex u, Vertex w, int cluster, int x, int y, int z, boolean iso) {
		Edge e = new Edge(nextInterfaceId++, cluster, new CellTranslation(x, y, z), iso);
		graph.addEdge(u, w, e);
		return e;
	}

	Edge add(int interfaceId, Vertex u, Vertex w, int cluster, int x, int y, int z, boolean iso) {
		Edge e = new Edge(interfaceId, cluster, new CellTranslation(x, y, z), iso);
		graph.addEdge(u, w, e);
		return e;
	}

	static CellTranslation t(int x, int y, int z) {
		return new CellTranslation(x, y, z);
	}
}
