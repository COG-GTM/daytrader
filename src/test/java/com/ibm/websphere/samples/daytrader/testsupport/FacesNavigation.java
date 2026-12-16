package com.ibm.websphere.samples.daytrader.testsupport;

import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Reads the navigation rules in WEB-INF/faces-config.xml so bean action outcomes can be checked against the page they navigate to. */
public final class FacesNavigation {

  /** faces-config.xml navigation: "from-view-id|from-outcome" -> to-view-id. */
  public static final Map<String, String> RULES = load();

  private FacesNavigation() {
  }


  private static Map<String, String> load() {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      Document doc = factory.newDocumentBuilder().parse(Paths.get("src/main/webapp/WEB-INF/faces-config.xml").toFile());
      Map<String, String> rules = new HashMap<>();
      NodeList ruleNodes = doc.getElementsByTagNameNS("*", "navigation-rule");
      for (int i = 0; i < ruleNodes.getLength(); i++) {
        Element rule = (Element) ruleNodes.item(i);
        String from = rule.getElementsByTagNameNS("*", "from-view-id").item(0).getTextContent().trim();
        NodeList cases = rule.getElementsByTagNameNS("*", "navigation-case");
        for (int j = 0; j < cases.getLength(); j++) {
          Element navCase = (Element) cases.item(j);
          String outcome = navCase.getElementsByTagNameNS("*", "from-outcome").item(0).getTextContent().trim();
          String to = navCase.getElementsByTagNameNS("*", "to-view-id").item(0).getTextContent().trim();
          rules.put(from + "|" + outcome, to);
        }
      }
      return rules;
    } catch (Exception e) {
      throw new IllegalStateException("cannot read faces-config.xml", e);
    }
  }
}
