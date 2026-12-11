import io.github.smartbookphrase.HeaderPolicy;
public final class HeaderPolicyTest {
    public static void main(String[] args) {
        if (HeaderPolicy.count(false) != 2 || HeaderPolicy.count(true) != 3 ||
            HeaderPolicy.type(0) != 0 || HeaderPolicy.type(1) != 1 || HeaderPolicy.type(2) != 2)
            throw new AssertionError("Unexpected reader header layout");
        System.out.println("PASS: header layout checks");
    }
}
