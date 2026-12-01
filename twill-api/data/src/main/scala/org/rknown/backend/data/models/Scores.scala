package org.rknown.backend.data.models

import org.rknown.backend.core.models.Score

object Scores {

//  case class TypeScore(maxMatch: Score.MaxScore[Int], frequency: Score.MaxScore[Int]) extends Score.CombScore2(maxMatch, frequency)
//
  case class InternalPathScore(maxMatch: Score.MaxScore[Int], maxScope: Score.MaxScope, frequency: Score.MaxScore[Int]) extends Score.CombScore2(Score.MaxScore(maxMatch.value * frequency.value), maxScope)
//
  //case class ExternalPathScore(maxMatch: Score.MaxScore[Int], luceneScore: Score.MaxScore[Double], frequency: Score.MaxScore[Int]) extends Score.CombScore3(maxMatch, luceneScore, frequency)
//
//  case class AggregatedPathScore(maxMatch: Score.MaxScore[Int], maxScope: Score.MaxScope, luceneScore: Score.MaxScore[Double], frequency: Score.MaxScore[Int]) extends Score.CombScore4(maxMatch, maxScope, luceneScore, frequency)
//
  case class FulltextScore(maxScope: Score.MaxScope, luceneScore: Score.MaxScore[Double]) extends Score.CombScore2(maxScope, luceneScore)
//
//  implicit val typeScoreOrdering: Ordering[TypeScore] = Ordering.by(x => x.ptype)
//
  implicit val internalPathScoreOrdering: Ordering[InternalPathScore] = Ordering.by(x => x.ptype)
//
//  implicit val externalPathScoreOrdering: Ordering[ExternalPathScore] = Ordering.by(x => x.ptype)
//
//  implicit val aggregatedPathScoreOrdering: Ordering[AggregatedPathScore] = Ordering.by(x => x.ptype)
//
  implicit val fulltextScoreOrdering: Ordering[FulltextScore] = Ordering.by(x => x.ptype)
//
//  implicit val aggregatedPathScoreMerger: MergeScore[AggregatedPathScore] = Score.combMerger4(AggregatedPathScore)
//
  //implicit val internalPathScoreMerger: MergeScore[InternalPathScore] = Score.combMerger3(InternalPathScore)
//
//  implicit val externalPathScoreMerger: MergeScore[ExternalPathScore] = Score.combMerger3(ExternalPathScore)
//
//  implicit val typeScoreMerger: MergeScore[TypeScore] = Score.combMerger2(TypeScore)

}
