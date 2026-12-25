package jp.launcher;

import java.util.List;

/** Performs tree operations on the launcher's bookmark entries. */
final class BookmarkTree {
    private final Entry root;

    BookmarkTree(Entry root) {
        this.root = root;
    }

    boolean remove(Entry source) {
        if (source == null)
            return false;
        return remove(root, source);
    }

    boolean isDescendant(Entry folder, Entry target) {
        if (folder == null || target == null)
            return false;
        if (folder == target)
            return true;
        if (!folder.isFolder())
            return false;
        for (Entry child : folder.children) {
            if (isDescendant(child, target))
                return true;
        }
        return false;
    }

    boolean moveToList(Entry source, List<Entry> targetList) {
        if (source == null || targetList == null)
            return false;
        Entry owner = findListOwner(targetList);
        if (owner == source || isDescendant(source, owner))
            return false;
        if (!remove(source))
            return false;
        targetList.add(source);
        return true;
    }

    boolean moveBeforeOrAfter(Entry source, Entry target, boolean after) {
        if (source == null || target == null || isDescendant(source, target))
            return false;
        List<Entry> targetList = findParentList(target);
        if (targetList == null)
            return false;
        if (!remove(source))
            return false;
        int targetIndex = targetList.indexOf(target);
        if (targetIndex < 0)
            return false;
        targetList.add(targetIndex + (after ? 1 : 0), source);
        return true;
    }

    List<Entry> findParentList(Entry target) {
        if (target == null)
            return null;
        if (root.children.contains(target))
            return root.children;
        return findParentList(root, target);
    }

    private boolean remove(Entry parent, Entry source) {
        if (parent.children.remove(source))
            return true;
        for (Entry child : parent.children) {
            if (remove(child, source))
                return true;
        }
        return false;
    }

    private Entry findListOwner(List<Entry> targetList) {
        if (root.children == targetList)
            return root;
        return findListOwner(root, targetList);
    }

    private Entry findListOwner(Entry parent, List<Entry> targetList) {
        for (Entry child : parent.children) {
            if (child.children == targetList)
                return child;
            Entry found = findListOwner(child, targetList);
            if (found != null)
                return found;
        }
        return null;
    }

    private List<Entry> findParentList(Entry parent, Entry target) {
        for (Entry child : parent.children) {
            if (child.children.contains(target))
                return child.children;
            List<Entry> found = findParentList(child, target);
            if (found != null)
                return found;
        }
        return null;
    }
}
