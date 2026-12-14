/*
 * Copyright 2020-2025 FINGO sp. z o.o.
 * Copyright 2025 sovt contributors
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.sovt.spata.schema

import dev.sovt.spata.schema.TypedRecord.*

import scala.annotation.unused
import scala.compiletime.constValueTuple
import scala.deriving.Mirror

/** CSV record representation with type-safe access to its values.
  * Typed records are created as result of schema validation.
  *
  * Typed records values are accessed similarly to regular records, as values referenced by string keys.
  * In contract to regular record, however, the keys are verified at compile time. See [[apply]] method for more.
  * The returned value has already required type, as declared by schema definition:
  * ```
  * val id: Int = record("id")
  * ```
  *
  * Thanks to this, in contrast to a regular [[Record]], field access operation through [[apply]]
  * and conversion to case class through [[to]] return required type directly, without wrapping it in `Either`.
  *
  * For `lineNum` and `rowNum` description see [[Record]].
  *
  * @see [[CSVSchema]] for information about schema validation.
  * @param keys actual record's keys
  * @param values actual record's values
  * @param lineNum last line number in source file this record is built from
  * @param rowNum row number in source file this record comes from
  * @tparam KS keys type - a tuple
  * @tparam VS values type - a tuple
  */
final class TypedRecord[KS <: Tuple, VS <: Tuple] private (
  private[schema] val keys: KS,
  private[schema] val values: VS,
  val lineNum: Int,
  val rowNum: Int
)(using @unused ev1: Tuple.Size[KS] =:= Tuple.Size[VS], @unused ev2: Tuple.Union[KS] <:< Key):

  /** Gets record value in type-safe manner.
    *
    * The key is verified at compile time and has to be present in the record to use it.
    * To achieve this, the provided key is required to have a singleton type. This works out of the box for literals,
    * but has to be declared explicitly for variables:
    * ```
    * val v1 = record("key") // OK
    * val key: "key" = "key"
    * val v2 = record(key) // OK
    * val wrong = "key"
    * val v3 = record(wrong) // does not compile
    * ```
    * The returned value has the type which has been declared for given field by schema definition and validation
    * (the proper type is inferred, you do not have to provide it explicitly):
    * ``` val value: Double = record("value") ```
    * The formal return type, `Select[K, KS, VS]`, is reduced to proper type through match type.
    *
    * @param key the key of retrieved field
    * @tparam K the key type - this is a singleton type representing the key
    * @return field value
    */
  def apply[K <: Key](key: K): Select[key.type, KS, VS] = get(key, keys, values)

  /** Converts typed record to a case class.
    *
    * Because typed record has already got all the values properly typed, it may be safely converted to a case class.
    * Assuming, that the record has a field `name` of type `String` and a field `birthdate` of type `LocalDate`,
    * the conversion is as simple as that:
    * ```
    * case class Person(name: String, birthdate: LocalDate)
    * val person = record.to[Person]
    * ```
    *
    * Please note that the conversion is name-based (case class field names have to match record fields),
    * is case sensitive and only shallow conversion is supported.
    * Case class may be narrower and effectively retrieve only a subset of record's fields.
    *
    * It is possible to use a tuple instead of case class.
    * In such a case the field names must match the "classic" tuple field naming convention: `_1`, `_2` etc.
    *
    * @tparam P the Product type to converter this record to
    * @return the requested case class or tuple
    */
  inline def to[P <: Product](using
    m: Mirror.ProductOf[P],
    ev: Tuple.Union[Tuple.Zip[m.MirroredElemLabels, m.MirroredElemTypes]] <:< Tuple.Union[Tuple.Zip[KS, VS]]
  ): P =
    val labels = constValueTuple[m.MirroredElemLabels].toArray.map(_.toString)
    val vals: Array[Any] = labels.map(l => get(l, keys, values))
    m.fromProduct(Tuple.fromArray(vals))

  /** Converts typed record to a named tuple.
    *
    * Because typed record has already got all the values properly typed, it may be safely converted to a typed tuple.
    * Assuming, that the record has a field `name` of type `String` and a field `birthdate` of type `LocalDate`,
    * the conversion is as simple as that:
    * ```
    * type Person = (name: String, birthdate: LocalDate)
    * val person = record.to[Person]
    * ```
    *
    * Please note that the conversion is name-based (named tuple field names have to match record fields),
    * is case sensitive and only shallow conversion is supported.
    * Named tuple may be narrower and effectively retrieve only a subset of record's fields.
    *
    * @tparam T the named tuple type to converter this record to
    * @return the requested named tuple
    */
  inline def to[T <: NamedTuple.AnyNamedTuple](using
    ev: Tuple.Union[Tuple.Zip[NamedTupleDecomposition.Names[T], NamedTupleDecomposition.DropNames[T]]] <:<
      Tuple.Union[Tuple.Zip[KS, VS]]
  ): T =
    val labels = constValueTuple[NamedTupleDecomposition.Names[T]].toArray.map(_.toString)
    val vals: Array[Any] = labels.map(l => get(l, keys, values))
    NamedTuple(Tuple.fromArray(vals)).asInstanceOf[T]

  /* Gets value from `values` matching the `key` from `keys`.
   * It walks keys and values in lockstep, consuming one key-value pair per step,
   * which mirrors how `Find` reduces the zipped tuple in the `Select` match type.
   * This is a dependently typed method corresponding to `Select` match type.
   */
  private def get[K <: Key, KS <: Tuple, VS <: Tuple](key: K, keys: KS, values: VS): Select[key.type, KS, VS] =
    val selected = ((keys, values): @unchecked) match
      case (`key` *: _, v *: _) => v
      case (_ *: tk, _ *: tv) => get(key, tk, tv)
    selected.asInstanceOf[Select[key.type, KS, VS]]

/** Typed record helper object. */
object TypedRecord:

  /** Match type to select the type of the value for key K by searching the zipped keys and values. */
  private[spata] type Find[K <: Key, Z <: Tuple] = Z match
    case (K, v) *: ? => v
    case ? *: t => Find[K, t]

  /** Match type to select type of value matching provided key. */
  type Select[K <: Key, KS <: Tuple, VS <: Tuple] = Find[K, Tuple.Zip[KS, VS]]

  /* Constructs typed record while constraining its keys and values. */
  private[schema] def apply[KS <: Tuple, VS <: Tuple](keys: KS, values: VS, lineNum: Int, rowNum: Int)(using
    ev1: Tuple.Size[KS] =:= Tuple.Size[VS],
    ev2: Tuple.Union[KS] <:< Key
  ): TypedRecord[KS, VS] =
    new TypedRecord[KS, VS](keys, values, lineNum, rowNum)
