package eppic.analysis.compare;

import java.util.ArrayList;
import java.util.List;

import javax.vecmath.Matrix4d;

import org.biojava.nbio.structure.xtal.SpaceGroup;

import eppic.commons.pisa.PisaInterface;
import eppic.commons.pisa.PisaInterfaceList;


public class SimpleInterface {


	
	private int id;
	
	private double area;
	
	private String chain1;
	private String chain2;
	
	private Matrix4d operator1;
	private Matrix4d operator2;
	
	public SimpleInterface() {
		
	}
	
	public int getId() {
		return id;
	}
	
	public void setId(int id) {
		this.id = id;
	}
	
	public double getArea() {
		return area;
	}
	
	public void setArea(double area) {
		this.area = area;
	}
	
	public String getChain1() {
		return chain1;
	}
	
	public void setChain1(String chain1) {
		this.chain1 = chain1;
	}
	
	public String getChain2() {
		return chain2;
	}
	
	public void setChain2(String chain2) {
		this.chain2 = chain2;
	}
	
	public Matrix4d getOperator1() {
		return operator1;
	}
	
	public void setOperator1(Matrix4d operator1) {
		this.operator1 = operator1;
	}
	
	public Matrix4d getOperator2() {
		return operator2;
	}
	
	public void setOperator2(Matrix4d operator2) {
		this.operator2 = operator2;
	}
	
	@Override
	public String toString() {
		return id+":"+chain1+"|"+chain2+"("+SpaceGroup.getAlgebraicFromMatrix(operator1)+"|"+SpaceGroup.getAlgebraicFromMatrix(operator2)+")"; 
	}

	
	public static SimpleInterface createSimpleInterfaceFromPisaInterface(PisaInterface pisaI) {
		SimpleInterface i = new SimpleInterface();
		
		i.setArea(pisaI.getInterfaceArea());
		i.setChain1(pisaI.getFirstMolecule().getChainId()); 
		i.setChain2(pisaI.getSecondMolecule().getChainId());
		i.setId(pisaI.getId());
		i.setOperator1(pisaI.getFirstMolecule().getTransf().getMatTransform());
		i.setOperator2(pisaI.getSecondMolecule().getTransf().getMatTransform());
		
		return i;
	}
	
	public static List<SimpleInterface> createSimpleInterfaceListFromPisaInterfaceList(PisaInterfaceList pisaInterfaces, double minArea) {
		
		List<SimpleInterface> list = new ArrayList<>();
		for (PisaInterface pisaI:pisaInterfaces) {
			if (pisaI.getInterfaceArea()>minArea && pisaI.isProtein()) {
				list.add(createSimpleInterfaceFromPisaInterface(pisaI));
			}
		}
		
		return list;
	}

}
