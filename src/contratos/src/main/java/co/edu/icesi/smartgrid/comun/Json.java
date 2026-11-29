package co.edu.icesi.smartgrid.comun;

public final class Json {

    private Json() {
    }

    public static String escapar(String texto) {
        if (texto == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (char ch : texto.toCharArray()) {
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    public static String campo(String json, String nombre) {
        String clave = "\"" + nombre + "\"";
        int i = json.indexOf(clave);
        if (i < 0) {
            return null;
        }
        int j = json.indexOf(':', i + clave.length()) + 1;
        while (j < json.length() && Character.isWhitespace(json.charAt(j))) {
            j++;
        }
        if (json.charAt(j) == '"') {
            int fin = j + 1;
            StringBuilder sb = new StringBuilder();
            while (fin < json.length() && json.charAt(fin) != '"') {
                if (json.charAt(fin) == '\\' && fin + 1 < json.length()) {
                    fin++;
                }
                sb.append(json.charAt(fin));
                fin++;
            }
            return sb.toString();
        }
        int fin = j;
        while (fin < json.length() && ",}".indexOf(json.charAt(fin)) < 0) {
            fin++;
        }
        return json.substring(j, fin).trim();
    }
}
