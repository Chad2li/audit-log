package io.github.chad2li.audit.core.model;

public class AuditItem {
    private Long id;
    private String tenantId = "";
    private int priority = 100;
    private String itemCode;
    private String module;
    private String titleSpel;
    private String contentSpel;
    private String remark;
    private boolean enabled = true;
    private long revision;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId == null ? "" : tenantId; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }
    public String getTitleSpel() { return titleSpel; }
    public void setTitleSpel(String titleSpel) { this.titleSpel = titleSpel; }
    public String getContentSpel() { return contentSpel; }
    public void setContentSpel(String contentSpel) { this.contentSpel = contentSpel; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getRevision() { return revision; }
    public void setRevision(long revision) { this.revision = revision; }
}
