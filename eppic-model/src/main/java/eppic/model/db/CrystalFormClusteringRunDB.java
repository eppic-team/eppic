package eppic.model.db;

import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Date;

/**
 * A complete clustering of all entries into crystal forms, at one sequence identity level and
 * grouping (see {@link CrystalFormMemberDB#getGrouping()}): what was run, with what parameters and
 * on what data. It is written when the run finishes, so the {@link CrystalFormMemberDB} and
 * {@link GlobalInterfaceClusterMemberDB} documents of a level and grouping are complete if and only
 * if there is one of these for them.
 */
@Table(name = "CrystalFormClusteringRun",
        indexes = @Index(name = "level-grouping_idx", columnList = "level,grouping", unique = true))
public class CrystalFormClusteringRunDB implements Serializable {

    private static final long serialVersionUID = 1L;

    private int level;
    private String grouping;
    /**
     * When the run finished
     */
    private Date runDate;
    /**
     * The release date of the most recent entry clustered: the data is that of the PDB release of that date
     */
    private Date latestEntryReleaseDate;
    private double minArea;
    private double contactOverlapCutoff;
    private double latticeOverlapCutoff;
    private int numEntries;
    private int numSets;
    private int numCrystalForms;
    private int numGlobalInterfaceClusters;
    /**
     * Where the sequence identity groups came from
     */
    private String dataApiUrl;
    /**
     * The version of the eppic tools that did the clustering, and the git sha they were built from
     */
    private String eppicVersion;
    private String eppicGitSha;

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    public String getGrouping() {
        return grouping;
    }

    public void setGrouping(String grouping) {
        this.grouping = grouping;
    }

    public Date getRunDate() {
        return runDate;
    }

    public void setRunDate(Date runDate) {
        this.runDate = runDate;
    }

    public Date getLatestEntryReleaseDate() {
        return latestEntryReleaseDate;
    }

    public void setLatestEntryReleaseDate(Date latestEntryReleaseDate) {
        this.latestEntryReleaseDate = latestEntryReleaseDate;
    }

    public double getMinArea() {
        return minArea;
    }

    public void setMinArea(double minArea) {
        this.minArea = minArea;
    }

    public double getContactOverlapCutoff() {
        return contactOverlapCutoff;
    }

    public void setContactOverlapCutoff(double contactOverlapCutoff) {
        this.contactOverlapCutoff = contactOverlapCutoff;
    }

    public double getLatticeOverlapCutoff() {
        return latticeOverlapCutoff;
    }

    public void setLatticeOverlapCutoff(double latticeOverlapCutoff) {
        this.latticeOverlapCutoff = latticeOverlapCutoff;
    }

    public int getNumEntries() {
        return numEntries;
    }

    public void setNumEntries(int numEntries) {
        this.numEntries = numEntries;
    }

    public int getNumSets() {
        return numSets;
    }

    public void setNumSets(int numSets) {
        this.numSets = numSets;
    }

    public int getNumCrystalForms() {
        return numCrystalForms;
    }

    public void setNumCrystalForms(int numCrystalForms) {
        this.numCrystalForms = numCrystalForms;
    }

    public int getNumGlobalInterfaceClusters() {
        return numGlobalInterfaceClusters;
    }

    public void setNumGlobalInterfaceClusters(int numGlobalInterfaceClusters) {
        this.numGlobalInterfaceClusters = numGlobalInterfaceClusters;
    }

    public String getDataApiUrl() {
        return dataApiUrl;
    }

    public void setDataApiUrl(String dataApiUrl) {
        this.dataApiUrl = dataApiUrl;
    }

    public String getEppicVersion() {
        return eppicVersion;
    }

    public void setEppicVersion(String eppicVersion) {
        this.eppicVersion = eppicVersion;
    }

    public String getEppicGitSha() {
        return eppicGitSha;
    }

    public void setEppicGitSha(String eppicGitSha) {
        this.eppicGitSha = eppicGitSha;
    }
}
