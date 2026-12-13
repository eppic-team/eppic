package eppic.model.db;

import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Date;

/**
 * The record of the thumbnails rendered for an entry by the image job (eppic.imgs.RenderImages in eppic-cli),
 * separate from the main EPPIC computation. One per entry, used to make the image job incremental:
 * <ul>
 *     <li>{@link #sourceKey} identifies the computation the images were rendered from (the entry's release date
 *     and the eppic version and build that computed it). An entry whose current key differs is a candidate for
 *     rendering.</li>
 *     <li>{@link #fingerprint} is a hash of everything the images depend on (the chains, operators and colours
 *     of every image, the entry's release date and {@link #renderVersion}). A candidate whose fingerprint did
 *     not change is not rendered again, which is what spares re-rendering the whole archive after a full
 *     recompute that didn't change any geometry.</li>
 * </ul>
 * The collection is not dropped by any of the loaders, so it survives full recomputes.
 */
@Table(name = "ImageRender",
        indexes = @Index(name = "entryId_idx", columnList = "entryId", unique = true))
public class ImageRenderDB implements Serializable {

    private static final long serialVersionUID = 1L;

    private String entryId;
    private String sourceKey;
    private String fingerprint;
    private int renderVersion;
    private int numImages;
    private Date renderedAt;

    public String getEntryId() {
        return entryId;
    }

    public void setEntryId(String entryId) {
        this.entryId = entryId;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public void setSourceKey(String sourceKey) {
        this.sourceKey = sourceKey;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public void setFingerprint(String fingerprint) {
        this.fingerprint = fingerprint;
    }

    public int getRenderVersion() {
        return renderVersion;
    }

    public void setRenderVersion(int renderVersion) {
        this.renderVersion = renderVersion;
    }

    public int getNumImages() {
        return numImages;
    }

    public void setNumImages(int numImages) {
        this.numImages = numImages;
    }

    public Date getRenderedAt() {
        return renderedAt;
    }

    public void setRenderedAt(Date renderedAt) {
        this.renderedAt = renderedAt;
    }
}
