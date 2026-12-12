import io.github.smartbookphrase.SavedDefinitionPolicy;
import io.github.smartbookphrase.SavedDefinitionPolicy.Entry;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
public final class SavedDefinitionPolicyTest {
    private static int checks;
    private static void eq(Object expected,Object actual){
        checks++;
        if(!Objects.equals(expected,actual))throw new AssertionError("Expected "+expected+"; got "+actual);
    }
    public static void main(String[] args){
        eq(true,SavedDefinitionPolicy.translationTab("translations",null));
        eq(true,SavedDefinitionPolicy.translationTab("custom:id:Deepseek","Translation"));
        eq(true,SavedDefinitionPolicy.translationTab("user-action-42","Translation"));
        eq(false,SavedDefinitionPolicy.translationTab("user-action-42","Summary"));
        eq(false,SavedDefinitionPolicy.translationTab("user-action-42",null));
        eq(false,SavedDefinitionPolicy.translationTab("custom:id:Deepseek","Summary"));
        eq(false,SavedDefinitionPolicy.translationTab("definition",null));
        eq(false,SavedDefinitionPolicy.translationTab("examples",null));
        eq("đường",SavedDefinitionPolicy.key(" ĐƯỜNG "));
        eq(true,SavedDefinitionPolicy.matches("Nào đó","vi","en","nào đó","vi","en",false));
        eq(false,SavedDefinitionPolicy.matches("nào","vi","en","nào đó","vi","en",false));
        eq(false,SavedDefinitionPolicy.matches("nào-đó","vi","en","nào đó","vi","en",false));
        eq(false,SavedDefinitionPolicy.matches("đường","vi","en","đường","vi","es",false));
        eq(false,SavedDefinitionPolicy.matches("đường","vi","en","đường","fr","en",false));
        eq(false,SavedDefinitionPolicy.matches("đường","vi","en","đường","vi","en",true));
        eq(Arrays.asList("sugar\n\nContext: Tôi ăn đường.","road\n\nContext: Tôi đi trên đường."),
            SavedDefinitionPolicy.rows(Arrays.asList(new Entry("sugar","Tôi ăn đường."),
                new Entry("road","Tôi đi trên đường."),new Entry("sugar","Tôi ăn đường."),new Entry(" ",null))));
        eq(Collections.singletonList("  to call  "),SavedDefinitionPolicy.rows(Collections.singletonList(new Entry("  to call  ",null))));
        eq(Collections.emptyList(),SavedDefinitionPolicy.rows(Collections.singletonList(new Entry("",null))));
        eq("sugar\n\nroad",SavedDefinitionPolicy.definitionText(Arrays.asList(
            new Entry("sugar","a"),new Entry("road","b"),new Entry("sugar","a"))));
        eq("  to call  ",SavedDefinitionPolicy.definitionText(Collections.singletonList(new Entry("  to call  ","context"))));
        eq(2,SavedDefinitionPolicy.distinctEntries(Arrays.asList(new Entry("same","one"),new Entry("same","two"),new Entry("same","one"))).size());
        eq("",SavedDefinitionPolicy.definitionText(Collections.singletonList(new Entry(" ",null))));
        System.out.println("PASS: "+checks+" saved-definition policy checks");
    }
}
