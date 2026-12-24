package android.content;

import java.util.ArrayList;
import java.util.List;

public class IntentFilter {
    private final List<String> actions = new ArrayList<>();
    public IntentFilter() {}
    public IntentFilter(String action) { actions.add(action); }
    public void addAction(String action) { actions.add(action); }
    public void addCategory(String category) {}
    public void addDataScheme(String scheme) {}
    public boolean hasAction(String action) { return actions.contains(action); }
    public int countActions() { return actions.size(); }
    public String getAction(int index) { return actions.get(index); }
}
