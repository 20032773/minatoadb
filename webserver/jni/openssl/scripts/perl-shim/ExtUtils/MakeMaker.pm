package ExtUtils::MakeMaker;
# Minimal stand-in for building OpenSSL: IPC::Cmd only needs MM->maybe_command().
use strict;
our $VERSION = '7.70';
package MM;
sub maybe_command {
    my ($self, $file) = @_;
    for my $candidate ($file, "$file.exe") {
        return $candidate if -f $candidate && -x _;
    }
    return;
}
1;
