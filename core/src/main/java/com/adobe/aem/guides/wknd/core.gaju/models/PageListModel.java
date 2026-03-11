package com.adobe.aem.guides.wknd.core.gaju.models;

import com.day.cq.wcm.api.Page;
import com.day.cq.wcm.api.PageManager;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.models.annotations.DefaultInjectionStrategy;
import org.apache.sling.models.annotations.Model;
import org.apache.sling.models.annotations.injectorspecific.SlingObject;
import org.apache.sling.models.annotations.injectorspecific.ValueMapValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

@Model(adaptables = SlingHttpServletRequest.class, defaultInjectionStrategy = DefaultInjectionStrategy.OPTIONAL)
public class PageListModel {

    private static final Logger LOG = LoggerFactory.getLogger(PageListModel.class);
    private static final int DEFAULT_PAGE_SIZE = 5;
    private static final String SELECTOR_PREFIX = "p";

    @SlingObject
    private SlingHttpServletRequest request;

    @SlingObject
    private ResourceResolver resourceResolver;

    @ValueMapValue
    private String sectionTitle;

    @ValueMapValue(name = "listFrom")
    private String listFrom;

    @ValueMapValue(name = "parentPage")
    private String parentPage;

    @ValueMapValue(name = "pageSize")
    private int pageSize;

    private List<ListItem> listItems = new ArrayList<>();
    private int currentPage = 0;
    private int totalPages = 0;
    private int totalItemCount = 0;
    private String currentPagePath;

    @PostConstruct
    protected void init() {
        PageManager pageManager = resourceResolver.adaptTo(PageManager.class);
        Page currentAemPage = pageManager != null
                ? pageManager.getContainingPage(request.getResource()) : null;
        currentPagePath = currentAemPage != null ? currentAemPage.getPath() : "";

        String[] selectors = request.getRequestPathInfo().getSelectors();
        for (String selector : selectors) {
            if (selector.startsWith(SELECTOR_PREFIX)) {
                try {
                    currentPage = Integer.parseInt(selector.substring(1));
                } catch (NumberFormatException e) {
                    currentPage = 0;
                }
            }
        }

        if (pageSize <= 0) pageSize = DEFAULT_PAGE_SIZE;

        List<ListItem> allItems;
        if ("static".equals(listFrom)) {
            allItems = buildStaticList();
        } else {
            allItems = buildChildList(currentAemPage);
        }

        totalItemCount = allItems.size();
        totalPages = (int) Math.ceil((double) allItems.size() / pageSize);
        if (currentPage >= totalPages && totalPages > 0) currentPage = totalPages - 1;

        int start = currentPage * pageSize;
        int end = Math.min(start + pageSize, allItems.size());
        if (start < allItems.size()) {
            listItems = allItems.subList(start, end);
        }
    }

    private List<ListItem> buildChildList(Page currentAemPage) {
        List<ListItem> items = new ArrayList<>();
        Page rootPage = null;

        if (parentPage != null && !parentPage.isEmpty()) {
            PageManager pm = resourceResolver.adaptTo(PageManager.class);
            rootPage = pm != null ? pm.getPage(parentPage) : null;
        } else {
            rootPage = currentAemPage;
        }

        if (rootPage != null) {
            Iterator<Page> children = rootPage.listChildren();
            while (children.hasNext()) {
                Page child = children.next();
                if (child.isHideInNav()) continue;
                if (child.getPath().equals(currentPagePath)) continue;

                String featuredLabel = getFeaturedLabel(child);
                String thumbnail = getThumbnail(child);

                items.add(new ListItem(
                        getTitle(child),
                        child.getPath() + ".html",
                        child.getDescription(),
                        child.getLastModified() != null ? child.getLastModified().getTime().toString() : null,
                        featuredLabel,
                        thumbnail));
            }
        }
        return items;
    }

    /**
     * Reads thumbnail from page properties.
     * AEM stores the page thumbnail at jcr:content/image/fileReference
     * or as the og:image / thumbnail property.
     */
    private String getThumbnail(Page page) {
        try {
            Resource content = page.getContentResource();
            if (content == null) return null;

            ValueMap props = content.getValueMap();

            // Check standard thumbnail property set via page properties
            String thumb = props.get("cq:featuredimage/fileReference", String.class);
            if (thumb != null && !thumb.isEmpty()) return thumb;

            // Check image child node (set via page properties thumbnail tab)
            Resource imageRes = content.getChild("image");
            if (imageRes != null) {
                String ref = imageRes.getValueMap().get("fileReference", String.class);
                if (ref != null && !ref.isEmpty()) return ref;
            }

            // Fallback: check thumbnail child node
            Resource thumbRes = content.getChild("thumbnail");
            if (thumbRes != null) {
                String ref = thumbRes.getValueMap().get("fileReference", String.class);
                if (ref != null && !ref.isEmpty()) return ref;
            }
        } catch (Exception e) {
            LOG.warn("Could not get thumbnail for page {}", page.getPath(), e);
        }
        return null;
    }

    /**
     * Reads featuredLabel hardcoded on any component inside the subpage's container.
     * In CRXDE: add property featuredLabel (String) on any component node under
     * /content/.../subpage/jcr:content/root/container/
     */
    private String getFeaturedLabel(Page page) {
        try {
            Resource content = page.getContentResource();
            if (content == null) return null;

            Resource container = content.getChild("root/container");
            if (container == null) container = content.getChild("root/responsivegrid");
            if (container == null) return null;

            Iterator<Resource> components = container.listChildren();
            while (components.hasNext()) {
                Resource comp = components.next();
                String label = comp.getValueMap().get("featuredLabel", String.class);
                if (label != null && !label.isEmpty()) return label;
            }
        } catch (Exception e) {
            LOG.warn("Could not read featuredLabel from page {}", page.getPath(), e);
        }
        return null;
    }

    private List<ListItem> buildStaticList() {
        List<ListItem> items = new ArrayList<>();
        Resource resource = request.getResource();
        String[] pages = resource.getValueMap().get("pages", String[].class);
        if (pages != null) {
            PageManager pm = resourceResolver.adaptTo(PageManager.class);
            for (String pagePath : pages) {
                if (pm != null) {
                    Page page = pm.getPage(pagePath);
                    if (page != null) {
                        items.add(new ListItem(
                                getTitle(page),
                                page.getPath() + ".html",
                                page.getDescription(),
                                page.getLastModified() != null ? page.getLastModified().getTime().toString() : null,
                                getFeaturedLabel(page),
                                getThumbnail(page)));
                    }
                }
            }
        }
        return items;
    }

    private String getTitle(Page page) {
        if (page.getNavigationTitle() != null) return page.getNavigationTitle();
        if (page.getTitle() != null) return page.getTitle();
        return page.getName();
    }

    public String getPreviousPageUrl() {
        int prev = currentPage - 1;
        if (prev <= 0) return currentPagePath + ".html";
        return currentPagePath + ".p" + prev + ".html";
    }

    public String getNextPageUrl() {
        return currentPagePath + ".p" + (currentPage + 1) + ".html";
    }

    public int getCurrentPageDisplay()  { return currentPage + 1; }
    public boolean isHasMultiplePages() { return totalPages > 1; }
    public boolean isHasPreviousPage()  { return currentPage > 0; }
    public boolean isHasNextPage()      { return currentPage < totalPages - 1; }

    public String getSectionTitle()      { return sectionTitle; }
    public List<ListItem> getListItems() { return listItems; }
    public int getCurrentPage()          { return currentPage; }
    public int getTotalPages()           { return totalPages; }
    public int getTotalItemCount()       { return totalItemCount; }

    public static class ListItem {
        private final String title;
        private final String url;
        private final String description;
        private final String lastModified;
        private final String featuredLabel;
        private final String thumbnail;

        public ListItem(String title, String url, String description,
                        String lastModified, String featuredLabel, String thumbnail) {
            this.title = title;
            this.url = url;
            this.description = description;
            this.lastModified = lastModified;
            this.featuredLabel = featuredLabel;
            this.thumbnail = thumbnail;
        }

        public String getTitle()         { return title; }
        public String getUrl()           { return url; }
        public String getDescription()   { return description; }
        public String getLastModified()  { return lastModified; }
        public String getFeaturedLabel() { return featuredLabel; }
        public String getThumbnail()     { return thumbnail; }
    }
}