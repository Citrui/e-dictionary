import com.dayword.dictionary.MdxReader;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import kotlin.Unit;

/** Local integration probe; does not upload or bundle the user's dictionary. */
class CheckDictionary {
    public static void main(String[] args) throws Exception {
        try (MdxReader reader = new MdxReader(new File(args[0]))) {
            List<MdxReader.Key> keys = reader.readIndex((done,total) -> Unit.INSTANCE);
            System.out.println("Keys=" + keys.size() + "; blocks=" + reader.recordBlocks().size() + "; title=" + reader.getTitle());
            Map<String,Integer> index = new HashMap<>();
            for (int i=0; i<keys.size(); i++) index.putIfAbsent(keys.get(i).getWord(),i);
            for (String word : List.of("apple","hello","encounter","dictionary","run")) {
                String target=word, html="";
                for (int hop=0; hop<12; hop++) {
                    Integer i=index.get(target);
                    if(i==null) throw new AssertionError("Missing: "+target);
                    long end=reader.getRecordSize();
                    for(int j=i+1;j<keys.size();j++) if(keys.get(j).getOffset()>keys.get(i).getOffset()) {end=keys.get(j).getOffset();break;}
                    html=reader.readRecord(keys.get(i).getOffset(),end-keys.get(i).getOffset());
                    if(!html.startsWith("@@@LINK=")) break;
                    target=html.substring(8).trim();
                }
                if(!html.contains("<") || html.startsWith("@@@LINK=")) throw new AssertionError("Invalid result: "+word);
                if (word.equals("encounter")) Files.writeString(Path.of("/tmp/dayword-example.html"), html);
                System.out.println(word+": "+html.length()+" characters; Chinese="+html.codePoints().anyMatch(c->c>=0x4e00 && c<=0x9fff));
            }
            System.out.println("enc suggestions: "+keys.stream().map(MdxReader.Key::getWord).filter(w->w.startsWith("enc")).limit(12).toList());
            for(int i=0;i<keys.size();i++) {
                long end=i+1<keys.size()?keys.get(i+1).getOffset():reader.getRecordSize();
                if(end>keys.get(i).getOffset()) reader.readRecord(keys.get(i).getOffset(),end-keys.get(i).getOffset());
            }
            System.out.println("All record blocks decoded and checksum-verified. PASS");
        }
    }
}
