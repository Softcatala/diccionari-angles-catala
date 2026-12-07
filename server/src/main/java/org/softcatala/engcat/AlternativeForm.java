package org.softcatala.engcat;

public class AlternativeForm {
  String text = "";
  String tags = "";
  String ipaUk = "";
  String ipaUs = "";
  //TODO: també pot haver-hi femení, p. ex. ós óssa

  public AlternativeForm(String text, String tags) {
    this(text, tags, "", "");
  }

  public AlternativeForm(String text, String tags, String ipaUk, String ipaUs) {
    this.text = text;
    this.tags = tags;
    this.ipaUk = ipaUk;
    this.ipaUs = ipaUs;
  }
  
  public String toString() {
    return text+" ["+tags+"]";
  }
}
