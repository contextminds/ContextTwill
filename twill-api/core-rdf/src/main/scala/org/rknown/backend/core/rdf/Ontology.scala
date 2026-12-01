package org.rknown.backend.core.rdf

import org.rknown.backend.core.rdf.Prefix._

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
object Ontology {

  //Rknown Classes
  val `cm:User`: TripleItem.PrefixedUri = cm :+ "User"
  val `cm:Workspace`: TripleItem.PrefixedUri = cm :+ "Workspace"
  val `cm:Team`: TripleItem.PrefixedUri = cm :+ "Team"
  val `cm:PrimaryTeam`: TripleItem.PrefixedUri = cm :+ "PrimaryTeam"
  val `cm:Graph`: TripleItem.PrefixedUri = cm :+ "Graph"
  val `cm:KnowledgeBase`: TripleItem.PrefixedUri = cm :+ "KnowledgeBase"
  val `cm:Folder`: TripleItem.PrefixedUri = cm :+ "Folder"

  //Rknown Data Classes
  val `cm:RKnownObject`: TripleItem.PrefixedUri = cm :+ "RKnownObject"
  val `cm:RKnownRelation`: TripleItem.PrefixedUri = cm :+ "RKnownRelation"
  val `cm:SemanticType`: TripleItem.PrefixedUri = cm :+ "SemanticType"
  val `owl:DataProperty`: TripleItem.PrefixedUri = owl :+ "DataProperty"
  val `owl:ObjectProperty`: TripleItem.PrefixedUri = owl :+ "ObjectProperty"
  val `rdfs:Class`: TripleItem.PrefixedUri = rdfs :+ "Class"
  val `rdf:Seq`: TripleItem.PrefixedUri = rdf :+ "Seq"
  val `cm:RKnownNote`: TripleItem.PrefixedUri = cm :+ "RKnownNote"
  val `cm:RKnownNote/NonIndexable`: TripleItem.PrefixedUri = cm :+ "RKnownNote/NonIndexable"
  val `cm:RKnownNote/Status`: TripleItem.PrefixedUri = cm :+ "RKnownNote/Status"

  //Rknown properties
  val `cm:private`: TripleItem.PrefixedUri = cm :+ "private"
  val `cm:viewer`: TripleItem.PrefixedUri = cm :+ "viewer"
  val `cm:id`: TripleItem.PrefixedUri = cm :+ "id"
  val `cm:password`: TripleItem.PrefixedUri = cm :+ "password"
  val `cm:firstLoginCode`: TripleItem.PrefixedUri = cm :+ "firstLoginCode"
  val `cm:isMemberOf`: TripleItem.PrefixedUri = cm :+ "isMemberOf"
  val `cm:linkSharing`: TripleItem.PrefixedUri = cm :+ "linkSharing"
  val `cm:linkSharingId`: TripleItem.PrefixedUri = cm :+ "linkSharingId"
  val `cm:member`: TripleItem.PrefixedUri = cm :+ "member"
  val `cm:metadata`: TripleItem.PrefixedUri = cm :+ "metadata"
  val `cm:tag`: TripleItem.PrefixedUri = cm :+ "tag"
  val `cm:folder`: TripleItem.PrefixedUri = cm :+ "folder"
  val `cm:parent`: TripleItem.PrefixedUri = cm :+ "parent"
  val `cm:linkedTo`: TripleItem.PrefixedUri = cm :+ "linkedTo"
  val `cm:type`: TripleItem.PrefixedUri = cm :+ "type"
  val `cm:mainType`: TripleItem.PrefixedUri = cm :+ "mainType"
  val `cm:mainLabel`: TripleItem.PrefixedUri = cm :+ "mainLabel"
  val `cm:relatedTo`: TripleItem.PrefixedUri = cm :+ "relatedTo"
  val `cm:thumbnail`: TripleItem.PrefixedUri = cm :+ "thumbnail"
  val `cm:locale`: TripleItem.PrefixedUri = cm :+ "locale"
  val `cm:scope`: TripleItem.PrefixedUri = cm :+ "scope"
  val `cm:subscription`: TripleItem.PrefixedUri = cm :+ "subscription"
  val `cm:codeString`: TripleItem.PrefixedUri = cm :+ "codeString"
  val `cm:codeType`: TripleItem.PrefixedUri = cm :+ "codeType"
  val `cmp:_mappedTo`: TripleItem.PrefixedUri = cmp :+ "_mappedTo"
  val `cm:hiddenBySystem`: TripleItem.PrefixedUri = cm :+ "hiddenBySystem"
  val `cm:isTextBox`: TripleItem.PrefixedUri = cm :+ "isTextBox"
  val `cm:timestamp`: TripleItem.PrefixedUri = cm :+ "timestamp"
  val `cm:group`: TripleItem.PrefixedUri = cm :+ "group"

  //annotations
  val `cm:order`: TripleItem.PrefixedUri = cm :+ "order"

  //other properties
  val `rdf:type`: TripleItem.PrefixedUri = rdf :+ "type"
  val `rdfs:label`: TripleItem.PrefixedUri = rdfs :+ "label"
  val `rdfs:editor`: TripleItem.PrefixedUri = rdfs :+ "editor"
  val `vcard:email`: TripleItem.PrefixedUri = vcard :+ "email"
  val `dc:creator`: TripleItem.PrefixedUri = dc :+ "creator"
  val `dc:modified`: TripleItem.PrefixedUri = dc :+ "modified"
  val `dc:created`: TripleItem.PrefixedUri = dc :+ "created"
  val `dc:description`: TripleItem.PrefixedUri = dc :+ "description"
  val `owl:sameAs`: TripleItem.PrefixedUri = owl :+ "sameAs"
  val `rdf:subject`: TripleItem.PrefixedUri = rdf :+ "subject"
  val `rdf:predicate`: TripleItem.PrefixedUri = rdf :+ "predicate"
  val `rdf:object`: TripleItem.PrefixedUri = rdf :+ "object"

  //user old semantic types
  val `cmt:_relatedQuestion`: TripleItem.PrefixedUri = Prefix.cmt :+ "_relatedQuestion"
  val `cmt:_relatedArticle`: TripleItem.PrefixedUri = Prefix.cmt :+ "_relatedArticle"
  val `cmt:_relatedHeading`: TripleItem.PrefixedUri = Prefix.cmt :+ "_relatedHeading"
  val `cmt:_relatedKeyword`: TripleItem.PrefixedUri = Prefix.cmt :+ "_relatedKeyword"
  val `cmt:_relatedMap`: TripleItem.PrefixedUri = Prefix.cmt :+ "_relatedMap"

  def `rdf:_`(num: Int): TripleItem.PrefixedUri = rdf :+ s"_$num"

}
