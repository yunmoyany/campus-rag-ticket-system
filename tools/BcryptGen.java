import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** 生成/校验 BCrypt 口令哈希，供 scripts/whwl-sync-local.ps1 在本地库中临时开户使用。 */
public class BcryptGen {
    public static void main(String[] args) {
        BCryptPasswordEncoder enc = new BCryptPasswordEncoder();
        if (args.length >= 2 && "--gen".equals(args[0])) {
            System.out.println(enc.encode(args[1]));
            return;
        }
        if (args.length >= 3 && "--check".equals(args[0])) {
            System.out.println(enc.matches(args[2], args[1]) ? "MATCH" : "NO");
            return;
        }
        System.out.println("usage: java BcryptGen.java --gen <password> | --check <hash> <password>");
    }
}
