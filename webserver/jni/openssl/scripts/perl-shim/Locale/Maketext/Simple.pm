package Locale::Maketext::Simple;
# Minimal stand-in for building OpenSSL: provides loc() that formats [_1]-style messages.
use strict;
sub import {
    my $caller = caller;
    no strict 'refs';
    *{"${caller}::loc"} = sub {
        my ($msg, @args) = @_;
        $msg =~ s/\[_(\d+)\]/defined $args[$1-1] ? $args[$1-1] : ''/ge;
        $msg =~ s/\[quant,_(\d+),([^\],]+)[^\]]*\]/"$args[$1-1] $2"/ge;
        return $msg;
    };
    *{"${caller}::loc_lang"} = sub { 1 };
}
1;
