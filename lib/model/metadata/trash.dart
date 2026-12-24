import 'package:equatable/equatable.dart';
import 'package:flutter/foundation.dart';

@immutable
class const TrashDetails({
  required final int id,
  required final String path,
  required final int dateMillis,

  /// The folder the item was in when it was deleted.
  ///
  /// Restoring used the entry's own directory, which by then is the trash
  /// folder itself, so a restore could not go back where the item came from and
  /// landed wherever the recovery path pointed. The origin is recorded at the
  /// moment of the delete and is what a restore aims at.
  final String? originDir,
}) extends Equatable {
  @override
  List<Object?> get props => [id, path, dateMillis, originDir];

  TrashDetails copyWith({
    int? id,
  }) {
    return TrashDetails(
      id: id ?? this.id,
      path: path,
      dateMillis: dateMillis,
      originDir: originDir,
    );
  }

  factory fromMap(Map map) {
    return TrashDetails(
      id: map['id'] as int,
      path: map['path'] as String,
      dateMillis: map['dateMillis'] as int,
      originDir: map['originDir'] as String?,
    );
  }

  Map<String, Object?> toMap() => {
    'id': id,
    'path': path,
    'dateMillis': dateMillis,
    'originDir': originDir,
  };

  Map<String, Object?> toDbMap() => toMap();
}
