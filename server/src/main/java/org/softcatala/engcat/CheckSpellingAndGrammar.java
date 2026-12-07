package org.softcatala.engcat;

import org.languagetool.JLanguageTool;
import org.languagetool.Language;
import org.languagetool.Languages;
import org.languagetool.rules.RuleMatch;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import net.sourceforge.argparse4j.ArgumentParsers;
import net.sourceforge.argparse4j.impl.Arguments;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;

public class CheckSpellingAndGrammar {

  private enum Kind {
    EXAMPLES, WORDS, BOTH
  }

  private enum Lang {
    EN, CA
  }

  private static final List<String> CA_DISABLED_RULES = Arrays.asList("UPPERCASE_SENTENCE_START", "COMMA_LOCUTION",
      "EXIGEIX_POSSESSIUS_V", "EXIGEIX_VERBS_CENTRAL", "VERBS_PRONOMINALS", "FRASE_INFINITIU", "NOMS_OPERACIONS");
  private static final List<String> EN_DISABLED_RULES = Arrays.asList("UPPERCASE_SENTENCE_START");


  private static class Group {
    final Kind kind;
    final Lang lang;
    final String outputFile;
    final Set<String> linesToIgnore = new HashSet<>();
    final JLanguageTool lt;
    BufferedWriter writer;
    int reports;

    Group(Kind kind, Lang lang, String outputFile) {
      this.kind = kind;
      this.lang = lang;
      this.outputFile = outputFile;
      this.lt = new JLanguageTool(getLanguage(lang));
      if (lang == Lang.CA) {
        this.lt.disableRules(CA_DISABLED_RULES);
      } else {
        this.lt.disableRules(EN_DISABLED_RULES);
      }
      loadIgnoreFile(ignorePathFor(outputFile), linesToIgnore);
    }
  }

  private final List<Group> groups = new ArrayList<>();

  CheckSpellingAndGrammar(String outputFile) {
    addGroup(Kind.BOTH, Lang.CA, outputFile);
  }

  private CheckSpellingAndGrammar() {
  }

  private Group addGroup(Kind kind, Lang lang, String outputFile) {
    Group group = new Group(kind, lang, outputFile);
    groups.add(group);
    return group;
  }

  public void check(List<Entry> entries) throws Exception {
    try {
      for (Group group : groups) {
        group.writer = new BufferedWriter(new FileWriter(group.outputFile, StandardCharsets.UTF_8));
      }
      for (Entry entry : entries) {
        if (entry.src.contains("termcat") || entry.area.contains("llengües")) {
          continue;
        }
        for (Group group : groups) {
          checkEntry(group, entry);
        }
      }
    } finally {
      for (Group group : groups) {
        if (group.writer != null) {
          group.writer.close();
        }
      }
    }
  }

  private void checkEntry(Group group, Entry entry) throws IOException {
    if (group.kind == Kind.EXAMPLES || group.kind == Kind.BOTH) {
      for (ExampleInSrcDict example : entry.examples) {
        checkText(group, group.lang == Lang.CA ? example.sentCat : example.sentEng);
      }
    }
    if (group.kind == Kind.WORDS || group.kind == Kind.BOTH) {
      for (Word word : entry.words[group.lang == Lang.CA ? 1 : 0]) {
        checkText(group, word.text);
      }
    }
  }

  private void checkText(Group group, String text) throws IOException {
    if (text == null || text.isEmpty()) {
      return;
    }
    List<RuleMatch> matches = group.lt.check(text);
    for (RuleMatch match : matches) {
      String output = match.getSentence().getText() + " ; " + match.getRule().getFullId()
          + " ; " + match.getSuggestedReplacements().toString();
      if (!group.linesToIgnore.contains(output.strip())) {
        writeOutput(group, output);
      }
    }
  }

  private static void writeOutput(Group group, String sentence) {
    try {
      group.writer.write(sentence);
      group.writer.newLine();
      System.out.println(sentence);
    } catch (IOException e) {
      System.err.println("S'ha produït un error en escriure el fitxer: " + e.getMessage());
    }
    group.reports++;
  }

  private static void loadIgnoreFile(String ignoreFile, Set<String> target) {
    File file = new File(ignoreFile);
    if (!file.isFile()) {
      return;
    }
    try {
      for (String line : Files.readAllLines(Paths.get(ignoreFile), StandardCharsets.UTF_8)) {
        String trimmed = line.strip();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
          continue;
        }
        target.add(trimmed);
      }
    } catch (IOException e) {
      System.err.println("Avís: no s'ha pogut llegir el fitxer d'ignorats " + ignoreFile + ": " + e.getMessage());
    }
  }

  private static Language getLanguage(Lang lang) {
    return Languages.getLanguageForShortCode(lang == Lang.CA ? "ca" : "en");
  }

  private static String ignorePathFor(String outputFile) {
    if (outputFile.endsWith(".txt")) {
      return outputFile.substring(0, outputFile.length() - 4) + ".ignore";
    }
    return outputFile + ".ignore";
  }

  public static void main(String[] args) throws Exception {
    ArgumentParser parser = ArgumentParsers.newFor("CheckSpellingAndGrammar").build().defaultHelp(true)
        .description("Comprova l'ortografia i la gramàtica del text anglès i català del diccionari.");
    parser.addArgument("--config").metavar("configFile").required(true)
        .type(Arguments.fileType().verifyIsFile()).help("fitxer de configuració");
    parser.addArgument("--examples").action(Arguments.storeTrue()).help("revisa els exemples");
    parser.addArgument("--words").action(Arguments.storeTrue()).help("revisa els termes (paraules)");
    parser.addArgument("--english").action(Arguments.storeTrue()).help("revisa el text anglès");
    parser.addArgument("--catalan").action(Arguments.storeTrue()).help("revisa el text català");
    parser.addArgument("--output-dir").metavar("outputDir").setDefault(".")
        .type(Arguments.fileType().verifyIsDirectory())
        .help("carpeta on es desen els fitxers de sortida (per defecte: el directori actual)");
    parser.addArgument("--done-only").action(Arguments.storeTrue())
        .help("revisa només les entrades amb done=\"yes\"");

    EngCatConfiguration conf;
    boolean examples;
    boolean words;
    boolean english;
    boolean catalan;
    String outputDir;
    boolean doneOnly;
    try {
      var parsed = parser.parseArgs(args);
      conf = new EngCatConfiguration(parsed.get("config"));
      examples = Boolean.TRUE.equals(parsed.getBoolean("examples"));
      words = Boolean.TRUE.equals(parsed.getBoolean("words"));
      english = Boolean.TRUE.equals(parsed.getBoolean("english"));
      catalan = Boolean.TRUE.equals(parsed.getBoolean("catalan"));
      outputDir = parsed.getString("output_dir");
      doneOnly = Boolean.TRUE.equals(parsed.getBoolean("done_only"));
    } catch (ArgumentParserException e) {
      parser.handleError(e);
      System.exit(1);
      return;
    }

    if (conf.srcFolder == null) {
      System.err.println("Cal indicar srcFolder al fitxer de configuració.");
      System.exit(1);
    }

    if (!examples && !words) {
      examples = true;
      words = true;
    }
    if (!english && !catalan) {
      english = true;
      catalan = true;
    }

    File dir = new File(outputDir);
    CheckSpellingAndGrammar checker = new CheckSpellingAndGrammar();
    if (examples && catalan) {
      checker.addGroup(Kind.EXAMPLES, Lang.CA, new File(dir, "spelling-examples-ca.txt").getPath());
    }
    if (examples && english) {
      checker.addGroup(Kind.EXAMPLES, Lang.EN, new File(dir, "spelling-examples-en.txt").getPath());
    }
    if (words && catalan) {
      checker.addGroup(Kind.WORDS, Lang.CA, new File(dir, "spelling-words-ca.txt").getPath());
    }
    if (words && english) {
      checker.addGroup(Kind.WORDS, Lang.EN, new File(dir, "spelling-words-en.txt").getPath());
    }

    conf.production = false;
    List<Entry> entries = loadEntries(conf);
    if (doneOnly) {
      entries.removeIf(entry -> !entry.done);
    }
    checker.check(entries);

    int total = 0;
    for (Group group : checker.groups) {
      System.out.println(group.outputFile + ": " + group.reports + " incidències");
      total += group.reports;
    }
    System.out.println("Total d'incidències: " + total);
  }

  private static List<Entry> loadEntries(EngCatConfiguration conf) throws Exception {
    List<Entry> entries = new ArrayList<>();
    File[] files = conf.srcFolder.listFiles(File::isFile);
    if (files == null) {
      System.err.println("No s'ha pogut llegir la carpeta: " + conf.srcFolder);
      return entries;
    }
    Arrays.sort(files);
    SAXParserFactory factory = SAXParserFactory.newInstance();
    SAXParser saxParser = factory.newSAXParser();
    for (File file : files) {
      if (!file.getName().endsWith(".xml")) {
        continue;
      }
      EntryHandler handler = new EntryHandler();
      handler.setConfiguration(conf);
      saxParser.parse(file, handler);
      entries.addAll(handler.getEntries());
    }
    return entries;
  }

}
