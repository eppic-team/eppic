package eppic.assembly;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import javax.vecmath.Point3i;
import org.jgrapht.UndirectedGraph;

public class GraphUtils {
	

	/**
	 * Get the sorted set of distinct interface cluster ids in the given graph.
	 * @param g
	 * @return
	 */
	public static <V extends ChainVertexInterface, E extends InterfaceEdgeInterface> SortedSet<Integer> getDistinctInterfaceClusters(UndirectedGraph<V,E> g) {
		SortedSet<Integer> interfClusterIds = new TreeSet<Integer>();
		for (E e:g.edgeSet()) {
			interfClusterIds.add(e.getClusterId());
		}
		return interfClusterIds;
	}
	
	/**
	 * Get the sorted set of distinct interface cluster ids in the given graph.
	 * @param g
	 * @return
	 */
	public static <V extends ChainVertexInterface, E extends InterfaceEdgeInterface> SortedSet<Integer> getDistinctInterfaces(UndirectedGraph<V,E> g) {
		SortedSet<Integer> interfIds = new TreeSet<Integer>();
		for (E e:g.edgeSet()) {
			interfIds.add(e.getInterfaceId());
		}
		return interfIds;
	}
	
	/**
	 * Get the number of distinct entities in the given graph by looking at the number of
	 * distinct entity ids. 
	 * @return
	 */
	public static <V extends ChainVertexInterface, E extends InterfaceEdgeInterface> int getNumDistinctEntities(UndirectedGraph<V,E> g) {
		
		Set<Integer> set = new HashSet<>();
		for (V vertex: g.vertexSet()) {
			set.add(vertex.getEntityId());
		}
					
		return set.size();
	}
	
	/**
	 * Get the sorted set of distinct entity ids in the given graph.
	 * @return
	 */
	public static <V extends ChainVertexInterface, E extends InterfaceEdgeInterface> SortedSet<Integer> getDistinctEntities(UndirectedGraph<V,E> g) {
		SortedSet<Integer> set = new TreeSet<>();
		for (V vertex: g.vertexSet()) {
			set.add(vertex.getEntityId());
		}
					
		return set;
	}
	

	private static <V extends ChainVertexInterface,E extends InterfaceEdgeInterface> Map<Integer,Integer> getInterfaceClusterIdsForVertex(UndirectedGraph<V, E> g, V v) {
		Map<Integer,Integer> set = new HashMap<>();
		for (InterfaceEdgeInterface e:g.edgesOf(v)) {
			if (set.containsKey(e.getClusterId())) {
				set.put(e.getClusterId(), set.get(e.getClusterId()) + 1 );
			} else {
				set.put(e.getClusterId(), 1);	
			}							
		}
		return set;
	}
	
	/**
	 * Returns a string representation of the graph with one edge per line.
	 * Edges are sorted according to their interface ids.
	 * @param g
	 * @return
	 */
	public static <V extends ChainVertexInterface,E extends InterfaceEdgeInterface> String asString(UndirectedGraph<V, E> g) {
		List<E> sortedEdges = new ArrayList<E>();
		sortedEdges.addAll(g.edgeSet());
		Collections.sort(sortedEdges, new Comparator<E>() {
			@Override
			public int compare(E o1, E o2) {
				return new Integer(o1.getInterfaceId()).compareTo(new Integer(o2.getInterfaceId()));
			}			
		});

		StringBuilder sb = new StringBuilder();
		
		for (E edge:sortedEdges) {
			V first = g.getEdgeSource(edge);
			V second = g.getEdgeTarget(edge);
			Point3i xtalT = edge.getXtalTrans();
			
			sb.append(String.format("Edge %d (%d) between %s (%d) - %s (%d) [%2d,%2d,%2d]\n", 
					edge.getInterfaceId(),
					edge.getClusterId(),
					first.getChainId()+first.getOpId(), 
					first.getEntityId(),
					second.getChainId()+second.getOpId(),
					second.getEntityId(),
					xtalT.x,xtalT.y,xtalT.z));
			

		}
		
		return sb.toString();

	}
	
	public static <V extends ChainVertexInterface,E extends InterfaceEdgeInterface> String toDot(UndirectedGraph<V, E> g, String title) {
//		// Run with dot -Tpng -Kneato -O -n2 dotfile
//		digraph "{{title}}" {
//		{{#graph2D.vertexSet}}
//			"{{toString}}" [ pos="{{center.x}},{{center.y}}"{{#colorStr}} color="#{{colorStr}}" fillcolor="#{{colorStr}}"{{/colorStr}}]
//		{{/graph2D.vertexSet}}
//
//		{{#graph2D.edgeSet}}
//			"{{source}}" -> "{{target}}" {{#colorStr}}[ color="#{{colorStr}}" ]{{/colorStr}}
//		{{/graph2D.edgeSet}}
//	}
		StringBuilder str = new StringBuilder()
				.append(String.format("digraph \"%s\" {%n", title));
		
		for(E e : g.edgeSet()) {
			V s = g.getEdgeSource(e);
			V t = g.getEdgeTarget(e);
			str.append(String.format("\"%s\" -> \"%s\" [label=\"%s %s\"]%n", s, t, e.toString(), e.getXtalTransString() ));
		}
		
		str.append(String.format("}%n"));
		return str.toString();
	}
	
}
