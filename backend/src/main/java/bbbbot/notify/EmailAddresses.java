package bbbbot.notify;

import java.util.regex.Pattern;

/**
 * Grobe Pruefung einer E-Mail-Adresse: genau ein @, keine Leerzeichen, nicht
 * zu lang. Bewusst grosszuegig (auch Intranet-Domains ohne Punkt) - ob die
 * Adresse wirklich existiert, entscheidet ohnehin erst der Mailserver.
 */
public final class EmailAddresses {

    private static final Pattern SIMPLE = Pattern.compile("^[^@\\s]+@[^@\\s]+$");

    private EmailAddresses() {}

    public static boolean isValid(String email) {
        return email != null && email.length() <= 200 && SIMPLE.matcher(email).matches();
    }
}
