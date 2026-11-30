package eppic.db.loaders;

import eppic.model.db.InterfaceContactsDB;
import eppic.model.db.InterfaceResidueFeaturesDB;
import eppic.model.db.PdbInfoDB;

import java.util.List;

/**
 * Class that encapsulates the data for one entry
 */
public class EntryData {
    private PdbInfoDB pdbInfoDB;
    private List<InterfaceResidueFeaturesDB> interfResFeaturesDB;
    private List<InterfaceContactsDB> interfContactsDB;

    public EntryData(PdbInfoDB pdbInfoDB, List<InterfaceResidueFeaturesDB> interfResFeaturesDB) {
        this(pdbInfoDB, interfResFeaturesDB, null);
    }

    /**
     * @param interfContactsDB the contacts of the representative interfaces, null if not available
     * (e.g. read from a serialized file written before they were added)
     */
    public EntryData(PdbInfoDB pdbInfoDB, List<InterfaceResidueFeaturesDB> interfResFeaturesDB,
                     List<InterfaceContactsDB> interfContactsDB) {
        this.pdbInfoDB = pdbInfoDB;
        this.interfResFeaturesDB = interfResFeaturesDB;
        this.interfContactsDB = interfContactsDB;
    }

    public PdbInfoDB getPdbInfoDB() {
        return pdbInfoDB;
    }

    public void setPdbInfoDB(PdbInfoDB pdbInfoDB) {
        this.pdbInfoDB = pdbInfoDB;
    }

    public List<InterfaceResidueFeaturesDB> getInterfResFeaturesDB() {
        return interfResFeaturesDB;
    }

    public void setInterfResFeaturesDB(List<InterfaceResidueFeaturesDB> interfResFeaturesDB) {
        this.interfResFeaturesDB = interfResFeaturesDB;
    }

    public List<InterfaceContactsDB> getInterfContactsDB() {
        return interfContactsDB;
    }

    public void setInterfContactsDB(List<InterfaceContactsDB> interfContactsDB) {
        this.interfContactsDB = interfContactsDB;
    }
}
