package Pod::Usage;
# Minimal stand-in for building OpenSSL: configdata.pm only calls pod2usage() on bad options.
use strict;
use Exporter 'import';
our @EXPORT = ('pod2usage');
sub pod2usage { my %a = @_ == 1 ? (-exitval => $_[0]) : @_; exit($a{-exitval} // 2) }
1;
