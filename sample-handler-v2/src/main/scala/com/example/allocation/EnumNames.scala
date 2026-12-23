package com.example.allocation

import io.circe.derivation.Configuration

private[allocation] given enumNames: Configuration = Configuration.default.withScreamingSnakeCaseConstructorNames
