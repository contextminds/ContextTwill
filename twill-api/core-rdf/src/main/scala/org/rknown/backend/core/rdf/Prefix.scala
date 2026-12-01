package org.rknown.backend.core.rdf

import org.rknown.backend.core.rdf.Prefix.Concatenated

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
trait Prefix {
  def prefix: String
  def nameSpace: String

  def :+(localName: String): TripleItem.PrefixedUri = TripleItem.PrefixedUri(this, localName)

  def concat(prefix: String, suffix: String): Prefix = new Concatenated(this, prefix, suffix)

  override def hashCode(): Int = prefix.hashCode + nameSpace.hashCode

  override def equals(obj: Any): Boolean = obj match {
    case x: Prefix => (this eq x) || (x.prefix == this.prefix && x.nameSpace == this.nameSpace)
    case _ => false
  }
}

object Prefix {

  private case class Common(prefix: String, nameSpace: String) extends Prefix

  private class Concatenated(that: Prefix, val prefix: String, suffix: String) extends Prefix {
    def nameSpace: String = s"${that.nameSpace}$suffix"
  }

  def apply(prefix: String, nameSpace: String): Prefix = Common(prefix, nameSpace)

  def apply(nameSpace: String): Prefix = Common("", nameSpace)

  def unapply(prefix: Prefix): Option[(String, String)] = Some(prefix.prefix, prefix.nameSpace)

  val cm: Prefix = Common("cm", "http://rknown.com/")
  val cmdata: Prefix = cm.concat("cmdata", "data/")

  val cmo: Prefix = cmdata.concat("cmo", "RKnownObject/")
  val cme: Prefix = cmdata.concat("cme", s"RKnownRelation/")
  val cmp: Prefix = cmdata.concat("cmp", s"ObjectProperty/")
  //inversed
  val icmp: Prefix = cmdata.concat("icmp", "ObjectProperty/inversed/")
  val cmd: Prefix = cmdata.concat("cmd", "DataProperty/")
  val cmt: Prefix = cmdata.concat("cmt", "RKnownType/")
  val cma: Prefix = cmdata.concat("cma", "SemanticType/")
  val cmu: Prefix = cmdata.concat("cmu", "User/")
  val cmb: Prefix = cmdata.concat("cmu", "KnowledgeBase/")
  val cmg: Prefix = cmdata.concat("cmg", "Graph/")
  val cms: Prefix = cmdata.concat("cms", "Folder/")
  val cmr: Prefix = cmdata.concat("cmr", "Workspace/")
  val cmm: Prefix = cmdata.concat("cmm", "Team/")
  val cmc: Prefix = cmdata.concat("cms", "Code/")
  val cml: Prefix = cm.concat("cml", "permissionLevel/")

  //inversed
  val icm: Prefix = cm.concat("icm", "inversed/")
  val db: Prefix = Common("db", "http://dbpedia.org/")
  val dbr: Prefix = db.concat("dbr", "resource/")
  val dbo: Prefix = db.concat("dbo", "ontology/")
  val idbo: Prefix = dbo.concat("idbo", "inversed/")

  val rdfs: Prefix = Common("rdfs", "http://www.w3.org/2000/01/rdf-schema#")
  val rdf: Prefix = Common("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#")
  val dc: Prefix = Common("dc", "http://purl.org/dc/terms/")
  val owl: Prefix = Common("owl", "http://www.w3.org/2002/07/owl#")
  val vcard: Prefix = Common("vcard", "http://www.w3.org/2006/vcard/ns#")

  //inside map object uri prefixes
  val cmdh: Prefix = cmdata.concat("cmdh", "Heading/")
  val cmda: Prefix = cmdata.concat("cmda", "Article/")
  val cmdk: Prefix = cmdata.concat("cmdk", "Keyword/")
  val cmdt: Prefix = cmdata.concat("cmdt", "RelatedTopic/")
  val cmdg: Prefix = cmdata.concat("cmdg", "RKnownGraph/")

  val mainPrefixes: List[Prefix] = List(
    cmo,
    cme,
    icmp,
    cmp,
    cmd,
    cmt,
    cmu,
    cmg,
    cms,
    cmr,
    cmm,
    cmc,
    cml,
    cmb,
    cma,
    cmdh,
    cmda,
    cmdk,
    cmdt,
    cmdg,
    icm,
    cm,
    dbr,
    idbo,
    dbo,
    db,
    rdfs,
    rdf,
    dc,
    owl,
    vcard
  )

}